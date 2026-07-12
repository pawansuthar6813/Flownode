package com.flownode.backend.core.execution.context;

import com.flownode.backend.core.state.NodeState;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Holds all mutable state for a single workflow execution run.
 *
 * <p>Stores per-node execution states, shared data produced and
 * consumed by nodes, and condition evaluation results used by the
 * router to select branches.
 *
 * <p>This context is created fresh for each call to
 * {@link com.flownode.backend.core.execution.engine.WorkflowExecutor#execute}
 * and is not shared across runs.
 */
public class WorkflowExecutionContext {

    private final String workflowId;

    private final Map<String, Object> data = new HashMap<>();

    /** Per-node execution state. Absent entries are treated as CREATED. */
    private final Map<String, NodeState> nodeStates = new HashMap<>();

    private final Map<String, Boolean> conditionResults = new HashMap<>();

    public WorkflowExecutionContext(String workflowId) {
        this.workflowId = workflowId;
    }

    // ----------------------------------------------------------------
    // Data store
    // ----------------------------------------------------------------

    public void put(String key, Object val) {
        data.put(key, val);
    }

    public Object get(String key) {
        return data.get(key);
    }

    public boolean contains(String key) {
        return data.containsKey(key);
    }

    public Map<String, Object> getAll() {
        return Collections.unmodifiableMap(data);
    }

    // ----------------------------------------------------------------
    // Node state
    // ----------------------------------------------------------------

    public void setNodeState(String nodeId, NodeState state) {
        nodeStates.put(nodeId, state);
    }

    /**
     * Returns the current execution state of a node.
     *
     * <p>Nodes that have never been touched by the executor are in
     * {@link NodeState#CREATED} — the true initial state of a node
     * that exists in the workflow definition but has not yet been
     * reached. This is distinct from {@link NodeState#PENDING}, which
     * represents a node that is actively awaiting a resource or approval.
     *
     * <p>Returning CREATED (not PENDING) for unseen nodes matters for
     * the skip propagator and the resolution snapshot builder: CREATED
     * is correctly classified as non-terminal, so join nodes whose
     * parents haven't been reached yet will not be prematurely resolved.
     *
     * @param nodeId workflow node identifier
     * @return current state, or {@link NodeState#CREATED} if not yet set
     */
    public NodeState getNodeState(String nodeId) {
        return nodeStates.getOrDefault(nodeId, NodeState.CREATED);
    }

    // ----------------------------------------------------------------
    // Condition results
    // ----------------------------------------------------------------

    public void setConditionResult(String nodeId, boolean result) {
        conditionResults.put(nodeId, result);
    }

    public boolean getConditionResult(String nodeId) {

        Boolean result = conditionResults.get(nodeId);

        if (result == null) {
            throw new RuntimeException(
                    "Condition result not found for node : " + nodeId
            );
        }

        return result;
    }

    // ----------------------------------------------------------------
    // Workflow identity
    // ----------------------------------------------------------------

    public String getWorkflowId() {
        return workflowId;
    }
}