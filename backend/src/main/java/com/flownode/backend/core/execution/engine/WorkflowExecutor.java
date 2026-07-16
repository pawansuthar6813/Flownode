package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.exception.NodeNotFoundException;
import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.JoinReadinessEvaluator;
import com.flownode.backend.core.execution.coordination.FailurePropagator;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.execution.routing.NodeRouter;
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

    public WorkflowExecutor(RetryExecutor retryExecutor, WorkflowValidator workflowValidator, NodeRouter nodeRouter) {
        this.retryExecutor = retryExecutor;
        this.workflowValidator = workflowValidator;
        this.nodeRouter = nodeRouter;
        this.compensationOrchestrator = new CompensationOrchestrator();
        this.failurePropagator = new FailurePropagator();
    }

    public static WorkflowExecutor create() {
        return new WorkflowExecutor(
                new RetryExecutor(new NodeExecutor()),
                new WorkflowValidator(),
                new NodeRouter(new JoinReadinessEvaluator())
        );
    }

    public void execute(Workflow workflow) {
        workflowValidator.validate(workflow);
        workflow.setWorkflowState(WorkflowState.RUNNING);

        WorkflowExecutionContext context = new WorkflowExecutionContext(workflow.getWorkflowId());
        ExecutionTracker executionTracker = new ExecutionTracker();
        ScheduledNodeTracker scheduledNodeTracker = new ScheduledNodeTracker();
        Queue<String> readyQueue = new LinkedList<>();

        scheduledNodeTracker.markScheduled(workflow.getStartNodeId());
        readyQueue.offer(workflow.getStartNodeId());

        boolean hasFailures = false;

        while (!readyQueue.isEmpty()) {
            if (context.getCancellationToken().isCancelled()) break;

            String currentNodeId = readyQueue.poll();
            if (!executionTracker.markExecuted(currentNodeId)) continue;

            Node currentNode = workflow.getNode(currentNodeId)
                    .orElseThrow(() -> new NodeNotFoundException(currentNodeId));

            try {
                retryExecutor.executeNode(currentNode, context);
                nodeRouter.route(currentNode, workflow, context, scheduledNodeTracker, readyQueue);
            } catch (Exception e) {
                context.setNodeState(currentNodeId, NodeState.FAILED);
                hasFailures = true;

                if (workflow.getFailurePolicy() == WorkflowFailurePolicy.FAIL_FAST) {
                    context.getCancellationToken().cancel();
                    workflow.setWorkflowState(WorkflowState.FAILED);
                    throw new RuntimeException("Workflow failed at node: " + currentNodeId, e);
                } else if (workflow.getFailurePolicy() == WorkflowFailurePolicy.COMPENSATE_ON_FAILURE) {
                    context.getCancellationToken().cancel();
                    workflow.setWorkflowState(WorkflowState.FAILED);
                    compensationOrchestrator.compensate(workflow, context);
                    throw new RuntimeException("Workflow failed and compensated at node: " + currentNodeId, e);
                } else if (workflow.getFailurePolicy() == WorkflowFailurePolicy.CONTINUE_ON_FAILURE) {
                    failurePropagator.propagateFailure(currentNodeId, workflow, context);
                }
            }
        }

        if (!context.getCancellationToken().isCancelled()) {
            workflow.setWorkflowState(hasFailures ? WorkflowState.FAILED : WorkflowState.COMPLETED);
        }
    }
}