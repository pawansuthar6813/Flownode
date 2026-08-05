package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.workflow.Workflow;

import java.util.List;
import java.util.Map;

/**
 * Scans for interrupted workflows on startup and initiates resumption.
 */
public class RecoveryService {
    private final SnapshotManager snapshotManager;
    private final ConcurrentWorkflowExecutor executor;
    private final Map<String, Workflow> workflowDefinitions;

    public RecoveryService(SnapshotManager snapshotManager, ConcurrentWorkflowExecutor executor, Map<String, Workflow> workflowDefinitions) {
        this.snapshotManager = snapshotManager;
        this.executor = executor;
        this.workflowDefinitions = workflowDefinitions;
    }

    public void recoverAll() {
        List<WorkflowSnapshot> interruptedRuns = snapshotManager.getPersistence().getSnapshotsByState(WorkflowState.RUNNING);

        for (WorkflowSnapshot snapshot : interruptedRuns) {
            Workflow workflow = workflowDefinitions.get(snapshot.getWorkflowId());
            if (workflow != null) {
                System.out.println("Recovering workflow: " + workflow.getWorkflowId());
                executor.resume(workflow, snapshot);
            } else {
                System.err.println("Cannot recover workflow " + snapshot.getWorkflowId() + " - definition not found.");
            }
        }
    }
}