package com.flownode.backend.core.persistence;

import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Contains serializable data structures representing the durable state of workflows.
 */
public class WorkflowModels {

    public static class WorkflowSnapshot {
        private final String workflowId;
        private final WorkflowState workflowState;
        private final Map<String, Object> contextData;
        private final Map<String, NodeState> nodeStates;
        private final Map<String, Boolean> conditionResults;
        private final List<String> executionOrder;
        private final Set<String> scheduledNodes;
        private final Set<String> executedNodes;
        private final long timestamp;

        public WorkflowSnapshot(String workflowId, WorkflowState workflowState, Map<String, Object> contextData,
                                Map<String, NodeState> nodeStates, Map<String, Boolean> conditionResults,
                                List<String> executionOrder, Set<String> scheduledNodes, Set<String> executedNodes) {
            this.workflowId = workflowId;
            this.workflowState = workflowState;
            this.contextData = contextData;
            this.nodeStates = nodeStates;
            this.conditionResults = conditionResults;
            this.executionOrder = executionOrder;
            this.scheduledNodes = scheduledNodes;
            this.executedNodes = executedNodes;
            this.timestamp = System.currentTimeMillis();
        }

        public String getWorkflowId() { return workflowId; }
        public WorkflowState getWorkflowState() { return workflowState; }
        public Map<String, Object> getContextData() { return contextData; }
        public Map<String, NodeState> getNodeStates() { return nodeStates; }
        public Map<String, Boolean> getConditionResults() { return conditionResults; }
        public List<String> getExecutionOrder() { return executionOrder; }
        public Set<String> getScheduledNodes() { return scheduledNodes; }
        public Set<String> getExecutedNodes() { return executedNodes; }
        public long getTimestamp() { return timestamp; }
    }

    public static class WorkflowHistoryRecord {
        private final String workflowId;
        private final long timestamp;
        private final WorkflowState finalState;
        private final String failureReason;

        public WorkflowHistoryRecord(String workflowId, WorkflowState finalState, String failureReason) {
            this.workflowId = workflowId;
            this.finalState = finalState;
            this.failureReason = failureReason;
            this.timestamp = System.currentTimeMillis();
        }

        public String getWorkflowId() { return workflowId; }
        public long getTimestamp() { return timestamp; }
        public WorkflowState getFinalState() { return finalState; }
        public String getFailureReason() { return failureReason; }
    }
}