package com.flownode.backend.core.execution.context;

import com.flownode.backend.core.state.NodeState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class WorkflowExecutionContext {
    private final String workflowId;

    private final Map<String, Object> data = new ConcurrentHashMap<>();
    private final Map<String, NodeState> nodeStates = new ConcurrentHashMap<>();
    private final Map<String, Boolean> conditionResults = new ConcurrentHashMap<>();

    private final CancellationToken cancellationToken = new CancellationToken();
    private final Map<String, List<NodeFailureRecord>> failureRecords = new ConcurrentHashMap<>();
    private final List<String> executionOrder = new CopyOnWriteArrayList<>();

    public WorkflowExecutionContext(String workflowId) {
        this.workflowId = workflowId;
    }

    public void put(String key, Object val) { data.put(key, val); }
    public Object get(String key) { return data.get(key); }
    public boolean contains(String key) { return data.containsKey(key); }
    public Map<String, Object> getAll() { return Collections.unmodifiableMap(data); }

    public void setNodeState(String nodeId, NodeState state) { nodeStates.put(nodeId, state); }
    public NodeState getNodeState(String nodeId) { return nodeStates.getOrDefault(nodeId, NodeState.CREATED); }

    public void setConditionResult(String nodeId, boolean result) { conditionResults.put(nodeId, result); }
    public boolean getConditionResult(String nodeId) {
        Boolean result = conditionResults.get(nodeId);
        if (result == null) {
            throw new RuntimeException("Condition result not found for node : " + nodeId);
        }
        return result;
    }

    public CancellationToken getCancellationToken() { return cancellationToken; }

    public void addFailureRecord(String nodeId, NodeFailureRecord record) {
        failureRecords.computeIfAbsent(nodeId, k -> new CopyOnWriteArrayList<>()).add(record);
    }

    public List<NodeFailureRecord> getFailureRecords(String nodeId) {
        return failureRecords.getOrDefault(nodeId, Collections.emptyList());
    }

    public void recordExecution(String nodeId) { executionOrder.add(nodeId); }
    public List<String> getExecutionOrder() { return Collections.unmodifiableList(executionOrder); }

    public String getWorkflowId() { return workflowId; }
}