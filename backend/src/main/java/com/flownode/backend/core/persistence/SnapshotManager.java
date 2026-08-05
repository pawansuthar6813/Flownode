package com.flownode.backend.core.persistence;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.tracking.ExecutionTracker;
import com.flownode.backend.core.execution.coordination.tracking.ScheduledNodeTracker;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.workflow.Workflow;

public class SnapshotManager {
    private final WorkflowPersistence persistence;

    public SnapshotManager(WorkflowPersistence persistence) {
        this.persistence = persistence;
    }

    public void saveFullSnapshot(Workflow workflow, WorkflowExecutionContext context,
                                 ExecutionTracker executionTracker, ScheduledNodeTracker scheduledNodeTracker) {
        WorkflowModels.WorkflowSnapshot snapshot = new WorkflowModels.WorkflowSnapshot(
                workflow.getWorkflowId(),
                workflow.getWorkflowState(),
                context.exportData(),
                context.exportNodeStates(),
                context.exportConditionResults(),
                context.getExecutionOrder(),
                scheduledNodeTracker.getTrackedNodes(),
                executionTracker.getTrackedNodes()
        );
        persistence.saveSnapshot(snapshot);
    }

    public void saveNodeState(String workflowId, String nodeId, NodeState state) {
        persistence.saveNodeState(workflowId, nodeId, state);
    }

    public void recordHistory(String workflowId, WorkflowState finalState, Throwable failure) {
        String reason = failure != null ? failure.getMessage() : null;
        persistence.saveHistory(new WorkflowModels.WorkflowHistoryRecord(workflowId, finalState, reason));
    }

    public WorkflowPersistence getPersistence() {
        return persistence;
    }
}