package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.execution.coordination.JoinReadinessEvaluator;
import com.flownode.backend.core.execution.routing.NodeRouter;
import com.flownode.backend.core.observability.ObservabilityRegistry;
import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.workflow.WorkflowRegistry;
import com.flownode.backend.core.workflow.validation.WorkflowValidator;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class ConcurrentWorkflowExecutor {
    private final ExecutorService workflowThreadPool;
    private final ConcurrentNodeExecutor concurrentNodeExecutor;
    private final WorkflowValidator workflowValidator;
    private final SnapshotManager snapshotManager;
    private final WorkflowRegistry workflowRegistry;
    private EngineServices engineServices; // Passed down to contexts

    public ConcurrentWorkflowExecutor(
            ExecutorService workflowThreadPool,
            ConcurrentNodeExecutor concurrentNodeExecutor,
            WorkflowValidator workflowValidator,
            SnapshotManager snapshotManager,
            WorkflowRegistry workflowRegistry) {
        this.workflowThreadPool = workflowThreadPool;
        this.concurrentNodeExecutor = concurrentNodeExecutor;
        this.workflowValidator = workflowValidator;
        this.snapshotManager = snapshotManager;
        this.workflowRegistry = workflowRegistry;
    }

    public static ConcurrentWorkflowExecutor create(int workflowParallelism, int nodeParallelism,
                                                    SnapshotManager snapshotManager, WorkflowRegistry registry,
                                                    ObservabilityRegistry obs) {
        return new ConcurrentWorkflowExecutor(
                Executors.newFixedThreadPool(workflowParallelism),
                new ConcurrentNodeExecutor(
                        new NodeExecutor(snapshotManager),
                        new NodeRouter(new JoinReadinessEvaluator()),
                        nodeParallelism,
                        snapshotManager,
                        obs
                ),
                new WorkflowValidator(),
                snapshotManager,
                registry
        );
    }

    public void setEngineServices(EngineServices engineServices) {
        this.engineServices = engineServices;
    }

    public CompletableFuture<Void> submit(Workflow workflow) {
        workflowValidator.validate(workflow);
        workflowRegistry.register(workflow);
        return CompletableFuture.runAsync(
                () -> concurrentNodeExecutor.execute(workflow, engineServices),
                workflowThreadPool
        );
    }

    public CompletableFuture<Void> resume(Workflow workflow, WorkflowSnapshot snapshot) {
        workflowValidator.validate(workflow);
        workflowRegistry.register(workflow);
        return CompletableFuture.runAsync(
                () -> concurrentNodeExecutor.resume(workflow, snapshot, engineServices),
                workflowThreadPool
        );
    }

    /**
     * Triggered by Time or Event Services to wake a hibernated workflow.
     */
    public void receiveWakeup(String workflowId, String nodeId, Map<String, Object> payload) {
        Workflow workflow = workflowRegistry.get(workflowId);
        if (workflow == null) throw new IllegalArgumentException("Unknown workflow in registry: " + workflowId);

        WorkflowSnapshot snapshot = snapshotManager.getPersistence().loadSnapshot(workflowId);
        if (snapshot == null) throw new IllegalArgumentException("No durable snapshot found for: " + workflowId);

        // Inject wakeup flag to prevent infinite loops
        snapshot.getContextData().put(nodeId + "_woken_up", true);
        if (payload != null) {
            snapshot.getContextData().putAll(payload);
        }

        // Transition state from WAITING to READY so resume() enqueues it
        snapshot.getNodeStates().put(nodeId, NodeState.READY);

        System.out.println("Asynchronous Wakeup Triggered -> Workflow: " + workflowId + " | Resuming Node: " + nodeId);
        resume(workflow, snapshot);
    }

    public void executeAll(Workflow... workflows) {
        CompletableFuture<?>[] futures = new CompletableFuture[workflows.length];
        for (int i = 0; i < workflows.length; i++) {
            futures[i] = submit(workflows[i]);
        }
        CompletableFuture.allOf(futures).join();
    }

    public void shutdown() {
        workflowThreadPool.shutdown();
        try {
            if (!workflowThreadPool.awaitTermination(60, TimeUnit.SECONDS)) {
                workflowThreadPool.shutdownNow();
            }
        } catch (InterruptedException e) {
            workflowThreadPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}