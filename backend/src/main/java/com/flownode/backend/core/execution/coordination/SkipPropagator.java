package com.flownode.backend.core.execution.coordination;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.tracking.ScheduledNodeTracker;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.workflow.Edge;
import com.flownode.backend.core.workflow.Workflow;

/**
 * Propagates SKIPPED state through workflow branches excluded from execution.
 *
 * <p>A node is marked SKIPPED only when ALL of the following hold:
 * <ol>
 *     <li>Every parent node has reached a terminal state
 *         (COMPLETED, FAILED, or SKIPPED).</li>
 *     <li>The node was never scheduled for execution on the active path.</li>
 * </ol>
 *
 * <h2>Algorithm — iterative worklist (BFS)</h2>
 *
 * <p>The previous implementation used a single-pass recursive DFS. That
 * approach fails for DAG join nodes: when a join has two parents on the
 * same skipped branch, the DFS reaches the join via the first parent,
 * finds the second parent not yet SKIPPED, and returns — with no mechanism
 * to re-evaluate the join once the second parent later transitions to SKIPPED.
 *
 * <p>The fix replaces recursion with a {@link SkipWorklist}. When a node is
 * successfully marked SKIPPED, all its children are enqueued for
 * re-evaluation. The loop continues until no candidates remain. Because
 * children are re-enqueued each time a new parent resolves, join nodes are
 * evaluated as many times as needed — once per parent that transitions to
 * SKIPPED — and will eventually satisfy the all-parents-terminal check.
 *
 * <h2>Interaction with the execution path</h2>
 *
 * <p>A node that was scheduled for execution via {@code ScheduledNodeTracker}
 * must never be overridden to SKIPPED, even if some of its parents happen to
 * be on a skipped branch. The {@code scheduledNodeTracker} check enforces this.
 *
 * @since 3.0
 */
public class SkipPropagator {

    private final ScheduledNodeTracker scheduledNodeTracker;

    /**
     * Constructs a SkipPropagator.
     *
     * @param scheduledNodeTracker tracker that records nodes already
     *                             enqueued for active execution — these
     *                             must never be marked SKIPPED
     */
    public SkipPropagator(ScheduledNodeTracker scheduledNodeTracker) {
        this.scheduledNodeTracker = scheduledNodeTracker;
    }

    /**
     * Propagates SKIPPED state starting from {@code seedNodeId},
     * using an iterative worklist to correctly handle DAG joins.
     *
     * <p>The seed is the immediate child of the non-taken condition
     * branch edge. From there, the worklist expands through all
     * reachable descendants, marking each eligible node SKIPPED and
     * enqueuing its children for subsequent evaluation.
     *
     * @param seedNodeId the first node on the non-taken branch
     * @param workflow   workflow definition
     * @param context    execution context holding per-node states
     */
    public void propagateSkip(
            String seedNodeId,
            Workflow workflow,
            WorkflowExecutionContext context) {

        SkipWorklist worklist = new SkipWorklist();
        worklist.seed(seedNodeId);

        while (!worklist.isEmpty()) {

            String nodeId = worklist.poll();

            // Already resolved — still propagate to children in case
            // they were enqueued before this node was marked SKIPPED
            // and haven't been evaluated yet.
            if (context.getNodeState(nodeId) == NodeState.SKIPPED) {
                enqueueChildren(nodeId, workflow, worklist);
                continue;
            }

            // A node on the active execution path must never be skipped,
            // regardless of what its sibling parents are doing.
            if (scheduledNodeTracker.isScheduled(nodeId)) {
                continue;
            }

            // A join node is only eligible when every one of its parents
            // has reached a terminal state. If any parent is still
            // non-terminal, do nothing — that parent is itself somewhere
            // in the skipped subtree and will re-enqueue this node once
            // it eventually transitions to SKIPPED.
            if (!allParentsTerminal(nodeId, workflow, context)) {
                continue;
            }

            context.setNodeState(nodeId, NodeState.SKIPPED);

            enqueueChildren(nodeId, workflow, worklist);
        }
    }

    // ----------------------------------------------------------------
    // Helpers
    // ----------------------------------------------------------------

    /**
     * Returns {@code true} if every parent of {@code nodeId} is in a
     * terminal state: COMPLETED, FAILED, or SKIPPED.
     *
     * <p>A node with no parents (e.g. the start node) trivially satisfies
     * this condition — {@code allMatch} over an empty set is {@code true}.
     * In practice the start node is never a skip candidate, but the logic
     * is safe regardless.
     */
    private boolean allParentsTerminal(
            String nodeId,
            Workflow workflow,
            WorkflowExecutionContext context) {

        for (String parentId : workflow.getParentNodeIds(nodeId)) {
            if (!isTerminal(context.getNodeState(parentId))) {
                return false;
            }
        }

        return true;
    }

    /**
     * Returns {@code true} if {@code state} is a terminal node state.
     *
     * <p>Terminal states are those from which a node will not transition
     * further: COMPLETED, FAILED, and SKIPPED.
     */
    private boolean isTerminal(NodeState state) {
        return state == NodeState.COMPLETED
                || state == NodeState.FAILED
                || state == NodeState.SKIPPED;
    }

    /**
     * Enqueues all direct children of {@code nodeId} into the worklist
     * so they are re-evaluated in the next loop iteration.
     */
    private void enqueueChildren(
            String nodeId,
            Workflow workflow,
            SkipWorklist worklist) {

        for (Edge edge : workflow.getOutgoingEdges(nodeId)) {
            worklist.enqueue(edge.getTargetNodeId());
        }
    }
}