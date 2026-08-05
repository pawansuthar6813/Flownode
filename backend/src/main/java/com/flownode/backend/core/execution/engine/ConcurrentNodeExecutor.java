package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.exception.NodeNotFoundException;
import com.flownode.backend.core.exception.NodeTimeoutException;
import com.flownode.backend.core.exception.SuspendExecutionException;
import com.flownode.backend.core.execution.config.TimeoutConfig;
import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.coordination.FailurePropagator;
import com.flownode.backend.core.execution.coordination.tracking.ExecutionTracker;
import com.flownode.backend.core.execution.coordination.tracking.ScheduledNodeTracker;
import com.flownode.backend.core.execution.node.BaseNode;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.execution.routing.NodeRouter;
import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.persistence.SnapshotRestorer;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.observability.ObservabilityRegistry;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class ConcurrentNodeExecutor {
    private final RetryExecutor retryExecutor;
    private final NodeRouter nodeRouter;
    private final ExecutorService nodeThreadPool;
    private final CompensationOrchestrator compensationOrchestrator;
    private final FailurePropagator failurePropagator;
    private final SnapshotManager snapshotManager;
    private final ObservabilityRegistry obs;

    public ConcurrentNodeExecutor(NodeExecutor nodeExecutor, NodeRouter nodeRouter,
                                  int parallelism, SnapshotManager snapshotManager,
                                  ObservabilityRegistry obs) {
        this.retryExecutor = new RetryExecutor(nodeExecutor);
        this.nodeRouter = nodeRouter;
        this.nodeThreadPool = Executors.newFixedThreadPool(parallelism);
        this.compensationOrchestrator = new CompensationOrchestrator();
        this.failurePropagator = new FailurePropagator();
        this.snapshotManager = snapshotManager;
        this.obs = obs;
    }

    public void execute(Workflow workflow, EngineServices engineServices) {
        WorkflowExecutionContext context = new WorkflowExecutionContext(workflow.getWorkflowId());
        context.setEngineServices(engineServices);
        ExecutionTracker executionTracker = new ExecutionTracker();
        ScheduledNodeTracker scheduledTracker = new ScheduledNodeTracker();
        BlockingQueue<String> readyQueue = new LinkedBlockingQueue<>();

        scheduledTracker.markScheduled(workflow.getStartNodeId());
        readyQueue.offer(workflow.getStartNodeId());

        runInternal(workflow, context, executionTracker, scheduledTracker, readyQueue);
    }

    public void resume(Workflow workflow, WorkflowSnapshot snapshot, EngineServices engineServices) {
        WorkflowExecutionContext context = SnapshotRestorer.restoreContext(snapshot);
        context.setEngineServices(engineServices);
        ExecutionTracker executionTracker = new ExecutionTracker(snapshot.getExecutedNodes());
        ScheduledNodeTracker scheduledTracker = new ScheduledNodeTracker(snapshot.getScheduledNodes());
        BlockingQueue<String> readyQueue = new LinkedBlockingQueue<>();

        for (String nodeId : snapshot.getScheduledNodes()) {
            NodeState state = context.getNodeState(nodeId);
            if (state == NodeState.CREATED || state == NodeState.READY || state == NodeState.RUNNING || state == NodeState.PENDING) {
                readyQueue.offer(nodeId);
                executionTracker.unmarkExecuted(nodeId);
            }
        }

        runInternal(workflow, context, executionTracker, scheduledTracker, readyQueue);
    }

    private void runInternal(Workflow workflow, WorkflowExecutionContext context, ExecutionTracker executionTracker,
                             ScheduledNodeTracker scheduledTracker, BlockingQueue<String> readyQueue) {
        workflow.setWorkflowState(WorkflowState.RUNNING);
        if(snapshotManager != null) snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledTracker);

        BlockingQueue<Object> completionSignal = new LinkedBlockingQueue<>();
        final Object SIGNAL = new Object();

        AtomicInteger inFlight = new AtomicInteger(0);
        AtomicReference<Throwable> firstFailure = new AtomicReference<>(null);

        while (true) {
            if (context.getCancellationToken().isCancelled()) break;

            String nodeId;
            while ((nodeId = readyQueue.poll()) != null) {
                if (firstFailure.get() != null && workflow.getFailurePolicy() != WorkflowFailurePolicy.CONTINUE_ON_FAILURE) {
                    break;
                }

                if (!executionTracker.markExecuted(nodeId)) continue;

                final String capturedId = nodeId;
                final Node capturedNode = workflow.getNode(capturedId)
                        .orElseThrow(() -> new NodeNotFoundException(capturedId));

                inFlight.incrementAndGet();

                nodeThreadPool.submit(() -> {
                    Object span = obs.startSpan("node-execute", workflow.getWorkflowId(), capturedId);
                    long start = System.currentTimeMillis();
                    try {
                        if (context.getCancellationToken().isCancelled()) return null;

                        if (capturedNode instanceof BaseNode && ((BaseNode) capturedNode).getTimeoutConfig() != null) {
                            TimeoutConfig tc = ((BaseNode) capturedNode).getTimeoutConfig();
                            Future<?> future = Executors.newSingleThreadExecutor().submit(() -> {
                                retryExecutor.executeNode(capturedNode, context);
                            });
                            try {
                                future.get(tc.getDuration(), tc.getUnit());
                            } catch (TimeoutException te) {
                                future.cancel(true);
                                throw new NodeTimeoutException("Node timed out: " + capturedId);
                            }
                        } else {
                            retryExecutor.executeNode(capturedNode, context);
                        }

                        if (firstFailure.get() == null || workflow.getFailurePolicy() == WorkflowFailurePolicy.CONTINUE_ON_FAILURE) {
                            nodeRouter.route(capturedNode, workflow, context, scheduledTracker, readyQueue);
                        }
                        obs.recordLatency("node.duration", System.currentTimeMillis() - start, "nodeId", capturedId);
                    } catch (SuspendExecutionException se) {
                        context.setNodeState(capturedId, NodeState.WAITING);
                    } catch (Throwable e) {
                        obs.incrementCounter("node.failures", "nodeId", capturedId);
                        context.setNodeState(capturedId, NodeState.FAILED);
                        firstFailure.compareAndSet(null, e);

                        if (workflow.getFailurePolicy() == WorkflowFailurePolicy.FAIL_FAST ||
                                workflow.getFailurePolicy() == WorkflowFailurePolicy.COMPENSATE_ON_FAILURE) {
                            context.getCancellationToken().cancel();
                        } else if (workflow.getFailurePolicy() == WorkflowFailurePolicy.CONTINUE_ON_FAILURE) {
                            failurePropagator.propagateFailure(capturedId, workflow, context);
                        }
                    } finally {
                        obs.endSpan(span);
                        inFlight.decrementAndGet();
                        completionSignal.offer(SIGNAL);
                        if(snapshotManager != null) snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledTracker);
                    }
                    return null;
                });
            }

            if (inFlight.get() == 0 && readyQueue.isEmpty()) break;

            try {
                completionSignal.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        Throwable failure = firstFailure.get();
        if (failure != null) {
            workflow.setWorkflowState(WorkflowState.FAILED);
            if (workflow.getFailurePolicy() == WorkflowFailurePolicy.COMPENSATE_ON_FAILURE) {
                context.getCancellationToken().reset();
                compensationOrchestrator.compensate(workflow, context);
            }
            if(snapshotManager != null) {
                snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledTracker);
                snapshotManager.recordHistory(workflow.getWorkflowId(), WorkflowState.FAILED, failure);
            }
            if (failure instanceof RuntimeException) throw (RuntimeException) failure;
            throw new RuntimeException("Workflow execution failed", failure);
        } else if (context.getCancellationToken().isCancelled()) {
            workflow.setWorkflowState(WorkflowState.FAILED);
        } else {
            boolean hasWaiting = context.exportNodeStates().values().stream().anyMatch(s -> s == NodeState.WAITING);
            workflow.setWorkflowState(hasWaiting ? WorkflowState.WAITING : WorkflowState.COMPLETED);
        }

        if(snapshotManager != null) {
            snapshotManager.saveFullSnapshot(workflow, context, executionTracker, scheduledTracker);
            snapshotManager.recordHistory(workflow.getWorkflowId(), workflow.getWorkflowState(), null);
        }
    }

    public void shutdown() {
        nodeThreadPool.shutdown();
        try {
            if (!nodeThreadPool.awaitTermination(60, TimeUnit.SECONDS)) nodeThreadPool.shutdownNow();
        } catch (InterruptedException e) {
            nodeThreadPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}