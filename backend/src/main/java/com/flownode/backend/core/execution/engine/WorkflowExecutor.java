package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.exception.NodeNotFoundException;
import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.JoinReadinessEvaluator;
import com.flownode.backend.core.execution.coordination.FailurePropagator;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.execution.routing.NodeRouter;
import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.persistence.SnapshotRestorer;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.workflow.validation.WorkflowValidator;
import com.flownode.backend.core.execution.coordination.tracking.ExecutionTracker;
import com.flownode.backend.core.execution.coordination.tracking.ScheduledNodeTracker;

import java.util.LinkedList;
import java.util.Queue;

public class WorkflowExecutor {
    private final RetryExecutor retryExecutor;
    private final WorkflowValidator workflowValidator;
    private final NodeRouter nodeRouter;
    private final CompensationOrchestrator compensationOrchestrator;
    private final FailurePropagator failurePropagator;
    private final SnapshotManager snapshotManager;

    public WorkflowExecutor(RetryExecutor retryExecutor, WorkflowValidator workflowValidator, NodeRouter nodeRouter, SnapshotManager snapshotManager) {
        this.retryExecutor = retryExecutor;
        this.workflowValidator = workflowValidator;
        this.nodeRouter = nodeRouter;
        this.snapshotManager = snapshotManager;
        this.compensationOrchestrator = new CompensationOrchestrator();
        this.failurePropagator = new FailurePropagator();
    }

    public void execute(Workflow workflow) {
        workflowValidator.validate(workflow);
        WorkflowExecutionContext context = new WorkflowExecutionContext(workflow.getWorkflowId());
        ExecutionTracker executionTracker = new ExecutionTracker();
        ScheduledNodeTracker scheduledNodeTracker = new ScheduledNodeTracker();
        Queue<String> readyQueue = new LinkedList<>();

        scheduledNodeTracker.markScheduled(workflow.getStartNodeId());
        readyQueue.offer(workflow.getStartNodeId());

        runInternal(workflow, context, executionTracker, scheduledNodeTracker, readyQueue);
    }

    public void resume(Workflow workflow, WorkflowSnapshot snapshot) {
        workflowValidator.validate(workflow);
        WorkflowExecutionContext context = SnapshotRestorer.restoreContext(snapshot);
        ExecutionTracker executionTracker = new ExecutionTracker(snapshot.getExecutedNodes());
        ScheduledNodeTracker scheduledNodeTracker = new ScheduledNodeTracker(snapshot.getScheduledNodes());
        Queue<String> readyQueue = new LinkedList<>();

        for (String nodeId : snapshot.getScheduledNodes()) {
            NodeState state = context.getNodeState(nodeId);
            if (state != NodeState.COMPLETED && state != NodeState.FAILED && state != NodeState.SKIPPED) {
                readyQueue.offer(nodeId);
                executionTracker.unmarkExecuted(nodeId); // Clears the way for re-execution
            }
        }

        runInternal(workflow, context, executionTracker, scheduledNodeTracker, readyQueue);
    }

    private void runInternal(Workflow workflow, WorkflowExecutionContext context, ExecutionTracker executionTracker,
                             ScheduledNodeTracker scheduledNodeTracker, Queue<String> readyQueue) {

        workflow.setWorkflowState(WorkflowState.RUNNING);
        if (snapshotManager != null) {
            snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledNodeTracker);
        }

        boolean hasFailures = false;
        Throwable terminalException = null;

        while (!readyQueue.isEmpty()) {
            if (context.getCancellationToken().isCancelled()) break;

            String currentNodeId = readyQueue.poll();
            if (!executionTracker.markExecuted(currentNodeId)) continue;

            Node currentNode = workflow.getNode(currentNodeId)
                    .orElseThrow(() -> new NodeNotFoundException(currentNodeId));

            try {
                retryExecutor.executeNode(currentNode, context);
                nodeRouter.route(currentNode, workflow, context, scheduledNodeTracker, readyQueue);

                if (snapshotManager != null) {
                    snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledNodeTracker);
                }
            } catch (Exception e) {
                context.setNodeState(currentNodeId, NodeState.FAILED);
                hasFailures = true;
                terminalException = e;

                if (workflow.getFailurePolicy() == WorkflowFailurePolicy.FAIL_FAST) {
                    context.getCancellationToken().cancel();
                    workflow.setWorkflowState(WorkflowState.FAILED);
                    break;
                } else if (workflow.getFailurePolicy() == WorkflowFailurePolicy.COMPENSATE_ON_FAILURE) {
                    context.getCancellationToken().cancel();
                    workflow.setWorkflowState(WorkflowState.FAILED);
                    context.getCancellationToken().reset(); // Allow compensations to run
                    compensationOrchestrator.compensate(workflow, context);
                    break;
                } else if (workflow.getFailurePolicy() == WorkflowFailurePolicy.CONTINUE_ON_FAILURE) {
                    failurePropagator.propagateFailure(currentNodeId, workflow, context);
                }
            }
        }

        if (!context.getCancellationToken().isCancelled()) {
            workflow.setWorkflowState(hasFailures ? WorkflowState.FAILED : WorkflowState.COMPLETED);
        }

        if (snapshotManager != null) {
            snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledNodeTracker);
            snapshotManager.recordHistory(workflow.getWorkflowId(), workflow.getWorkflowState(), terminalException);
        }

        if (terminalException != null && workflow.getFailurePolicy() != WorkflowFailurePolicy.CONTINUE_ON_FAILURE) {
            throw new RuntimeException("Workflow failed at terminal node", terminalException);
        }
    }
}