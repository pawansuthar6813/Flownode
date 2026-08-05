package com.flownode.backend.core.persistence;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;

/**
 * Rehydrates in-memory context and trackers from durable snapshots.
 */
public class SnapshotRestorer {
    public static WorkflowExecutionContext restoreContext(WorkflowModels.WorkflowSnapshot snapshot) {
        WorkflowExecutionContext context = new WorkflowExecutionContext(snapshot.getWorkflowId());
        context.importData(snapshot.getContextData());
        context.importNodeStates(snapshot.getNodeStates());
        context.importConditionResults(snapshot.getConditionResults());

        for (String executedNodeId : snapshot.getExecutionOrder()) {
            context.recordExecution(executedNodeId);
        }
        return context;
    }
}