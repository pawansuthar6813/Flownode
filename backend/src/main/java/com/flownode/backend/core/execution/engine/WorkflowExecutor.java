package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.exception.NodeNotFoundException;
import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.JoinReadinessEvaluator;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.execution.routing.NodeRouter;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.workflow.validation.WorkflowValidator;
import com.flownode.backend.core.execution.coordination.tracking.ExecutionTracker;
import com.flownode.backend.core.execution.coordination.tracking.ScheduledNodeTracker;


import java.util.LinkedList;
import java.util.Queue;

/**
 * Responsible for orchestrating workflow execution.
 *
 * <p>WorkflowExecutor coordinates graph traversal and delegates
 * individual node execution to specialized components.
 *
 * <p>Responsibilities:
 * <ul>
 *     <li>Validate workflow.</li>
 *     <li>Maintain the execution queue.</li>
 *     <li>Execute nodes.</li>
 *     <li>Delegate routing decisions to NodeRouter.</li>
 * </ul>
 *
 * <p>Future enhancements may include:
 * <ul>
 *     <li>Parallel execution</li>
 *     <li>Retries</li>
 *     <li>Timeouts</li>
 *     <li>Persistence</li>
 *     <li>Distributed execution</li>
 * </ul>
 *
 * <h2>Wiring note (since 3.0)</h2>
 *
 * <p>{@link NodeRouter} no longer accepts a {@code SkipPropagator} in its
 * constructor. {@code SkipPropagator} is now instantiated per condition
 * routing call inside {@code NodeRouter}, bound to the per-run
 * {@link ScheduledNodeTracker} that is already passed through
 * {@link NodeRouter#route}. Use {@link #create()} or
 * {@link #create(NodeExecutor, WorkflowValidator)} to obtain a correctly
 * wired instance without having to remember this detail.
 *
 * @since 3.0
 */
public class WorkflowExecutor {

    private final NodeExecutor nodeExecutor;
    private final WorkflowValidator workflowValidator;
    private final NodeRouter nodeRouter;

    /**
     * Constructs a WorkflowExecutor with explicit dependencies.
     *
     * <p>Callers are responsible for supplying a {@link NodeRouter}
     * constructed with only a {@link JoinReadinessEvaluator} — the old
     * two-argument form {@code new NodeRouter(evaluator, skipPropagator)}
     * no longer exists. Prefer {@link #create()} or
     * {@link #create(NodeExecutor, WorkflowValidator)} to avoid
     * misconfiguration.
     *
     * @param nodeExecutor      executes individual nodes
     * @param workflowValidator validates workflow structure before execution
     * @param nodeRouter        routes execution after each node completes
     */
    public WorkflowExecutor(
            NodeExecutor nodeExecutor,
            WorkflowValidator workflowValidator,
            NodeRouter nodeRouter) {

        this.nodeExecutor = nodeExecutor;
        this.workflowValidator = workflowValidator;
        this.nodeRouter = nodeRouter;
    }

    /**
     * Creates a fully wired WorkflowExecutor with default components.
     *
     * <p>This is the recommended construction path. It assembles the
     * correct dependency graph — including the updated {@link NodeRouter}
     * that no longer requires an external {@code SkipPropagator}.
     *
     * @return ready-to-use WorkflowExecutor
     */
    public static WorkflowExecutor create() {
        return new WorkflowExecutor(
                new NodeExecutor(),
                new WorkflowValidator(),
                new NodeRouter(new JoinReadinessEvaluator())
        );
    }

    /**
     * Creates a WorkflowExecutor with custom node executor and validator,
     * but default routing configuration.
     *
     * <p>Useful in tests that need to inject a custom executor or
     * validator while keeping the default routing behaviour.
     *
     * @param nodeExecutor      custom node executor
     * @param workflowValidator custom workflow validator
     * @return ready-to-use WorkflowExecutor
     */
    public static WorkflowExecutor create(
            NodeExecutor nodeExecutor,
            WorkflowValidator workflowValidator) {

        return new WorkflowExecutor(
                nodeExecutor,
                workflowValidator,
                new NodeRouter(new JoinReadinessEvaluator())
        );
    }

    /**
     * Executes the supplied workflow.
     *
     * @param workflow workflow to execute
     */
    public void execute(Workflow workflow) {

        workflowValidator.validate(workflow);

        workflow.setWorkflowState(WorkflowState.RUNNING);

        WorkflowExecutionContext context =
                new WorkflowExecutionContext(workflow.getWorkflowId());

        ExecutionTracker executionTracker =
                new ExecutionTracker();

        ScheduledNodeTracker scheduledNodeTracker =
                new ScheduledNodeTracker();

        Queue<String> readyQueue =
                new LinkedList<>();

        readyQueue.offer(workflow.getStartNodeId());

        scheduledNodeTracker.markScheduled(
                workflow.getStartNodeId()
        );

        while (!readyQueue.isEmpty()) {

            String currentNodeId = readyQueue.poll();

            if (executionTracker.isExecuted(currentNodeId)) {
                continue;
            }

            Node currentNode = workflow
                    .getNode(currentNodeId)
                    .orElseThrow(() ->
                            new NodeNotFoundException(currentNodeId));

            nodeExecutor.executeNode(
                    currentNode,
                    context
            );

            executionTracker.markExecuted(
                    currentNodeId
            );

            nodeRouter.route(
                    currentNode,
                    workflow,
                    context,
                    scheduledNodeTracker,
                    readyQueue
            );
        }

        workflow.setWorkflowState(WorkflowState.COMPLETED);
    }
}