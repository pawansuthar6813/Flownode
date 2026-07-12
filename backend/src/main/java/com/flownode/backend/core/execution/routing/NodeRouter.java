package com.flownode.backend.core.execution.routing;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.JoinReadinessEvaluator;
import com.flownode.backend.core.execution.coordination.SkipPropagator;
import com.flownode.backend.core.execution.coordination.tracking.ScheduledNodeTracker;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.workflow.Edge;
import com.flownode.backend.core.workflow.TransitionType;
import com.flownode.backend.core.workflow.Workflow;

import java.util.Queue;

/**
 * Responsible for routing workflow execution after a node
 * has successfully completed.
 *
 * <p>This component determines which child nodes become
 * eligible for execution based on the current node type.
 *
 * <p>Current routing strategies:
 * <ul>
 *     <li>Normal routing</li>
 *     <li>Condition routing</li>
 * </ul>
 *
 * <p>Future versions may support additional routing
 * strategies such as switch, event and parallel gateways.
 *
 * <p>Note on {@link SkipPropagator}: the propagator requires a
 * {@link ScheduledNodeTracker} that is scoped to the current workflow
 * run. Because {@code ScheduledNodeTracker} is created fresh per
 * execution inside {@link com.flownode.backend.core.execution.engine.WorkflowExecutor},
 * a new {@code SkipPropagator} is instantiated per {@code routeCondition}
 * call rather than held as a shared field. This keeps the propagator
 * correctly bound to the live tracker without requiring the executor
 * to rebuild the router on every run.
 *
 * @since 3.0
 */
public class NodeRouter {

    private final JoinReadinessEvaluator joinReadinessEvaluator;

    public NodeRouter(JoinReadinessEvaluator joinReadinessEvaluator) {
        this.joinReadinessEvaluator = joinReadinessEvaluator;
    }

    /**
     * Routes execution from the specified node.
     *
     * @param currentNode          current node
     * @param workflow             workflow definition
     * @param context              workflow execution context
     * @param scheduledNodeTracker scheduled node tracker for this run
     * @param readyQueue           execution queue
     */
    public void route(
            Node currentNode,
            Workflow workflow,
            WorkflowExecutionContext context,
            ScheduledNodeTracker scheduledNodeTracker,
            Queue<String> readyQueue) {

        switch (currentNode.getNodeType()) {

            case CONDITION:
                routeCondition(
                        currentNode,
                        workflow,
                        context,
                        scheduledNodeTracker,
                        readyQueue
                );
                break;

            default:
                routeNormal(
                        currentNode,
                        workflow,
                        context,
                        scheduledNodeTracker,
                        readyQueue
                );
        }
    }

    /**
     * Routes execution through a normal workflow transition.
     */
    private void routeNormal(
            Node currentNode,
            Workflow workflow,
            WorkflowExecutionContext context,
            ScheduledNodeTracker scheduledNodeTracker,
            Queue<String> readyQueue) {

        for (Edge edge : workflow.getOutgoingEdges(currentNode.getNodeId())) {

            if (edge.getTransitionType() != TransitionType.NORMAL) {
                continue;
            }

            scheduleChildNode(
                    edge.getTargetNodeId(),
                    workflow,
                    context,
                    scheduledNodeTracker,
                    readyQueue
            );
        }
    }

    /**
     * Routes execution through a condition node.
     *
     * <p>The branch matching the evaluated condition is scheduled for
     * execution. The opposite branch is handed to a fresh
     * {@link SkipPropagator} — constructed with the current run's
     * {@code scheduledNodeTracker} — which iteratively marks all
     * reachable nodes on that branch as SKIPPED, correctly handling
     * DAG join nodes that have multiple parents on the skipped branch.
     */
    private void routeCondition(
            Node currentNode,
            Workflow workflow,
            WorkflowExecutionContext context,
            ScheduledNodeTracker scheduledNodeTracker,
            Queue<String> readyQueue) {

        // Bind the propagator to this run's tracker.
        SkipPropagator skipPropagator = new SkipPropagator(scheduledNodeTracker);

        boolean decision =
                context.getConditionResult(currentNode.getNodeId());

        for (Edge edge : workflow.getOutgoingEdges(currentNode.getNodeId())) {

            boolean shouldFollow =
                    (decision &&
                            edge.getTransitionType() == TransitionType.CONDITION_TRUE)
                            ||
                            (!decision &&
                                    edge.getTransitionType() == TransitionType.CONDITION_FALSE);

            if (!shouldFollow) {

                skipPropagator.propagateSkip(
                        edge.getTargetNodeId(),
                        workflow,
                        context
                );

                continue;
            }

            scheduleChildNode(
                    edge.getTargetNodeId(),
                    workflow,
                    context,
                    scheduledNodeTracker,
                    readyQueue
            );
        }
    }

    /**
     * Schedules a child node if it is ready for execution
     * and has not already been scheduled.
     */
    private void scheduleChildNode(
            String childNodeId,
            Workflow workflow,
            WorkflowExecutionContext context,
            ScheduledNodeTracker scheduledNodeTracker,
            Queue<String> readyQueue) {

        if (!joinReadinessEvaluator.isReady(
                childNodeId,
                workflow,
                context)) {

            return;
        }

        if (scheduledNodeTracker.isScheduled(childNodeId)) {
            return;
        }

        scheduledNodeTracker.markScheduled(childNodeId);

        readyQueue.offer(childNodeId);
    }
}