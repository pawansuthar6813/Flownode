package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.execution.coordination.JoinReadinessEvaluator;
import com.flownode.backend.core.execution.routing.NodeRouter;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.workflow.validation.WorkflowValidator;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Workflow-level concurrency: runs multiple workflows simultaneously,
 * each in its own thread from a shared thread pool.
 *
 * <p>This is the first level of multithreading:
 * <ul>
 *     <li>One thread per workflow execution.</li>
 *     <li>Multiple workflows run in parallel across the pool.</li>
 *     <li>Node execution inside each workflow is delegated to
 *         {@link ConcurrentNodeExecutor}, which handles the second
 *         level of parallelism (parallel nodes within one workflow).</li>
 * </ul>
 *
 * <p>Usage:
 * <pre>
 *     ConcurrentWorkflowExecutor executor = ConcurrentWorkflowExecutor.create(8);
 *
 *     CompletableFuture&lt;Void&gt; f1 = executor.submit(workflow1);
 *     CompletableFuture&lt;Void&gt; f2 = executor.submit(workflow2);
 *
 *     CompletableFuture.allOf(f1, f2).join(); // wait for both
 *
 *     executor.shutdown();
 * </pre>
 *
 * @since 3.1
 */
public class ConcurrentWorkflowExecutor {

    // Thread pool for running multiple workflows concurrently
    private final ExecutorService workflowThreadPool;

    // The single-workflow executor that handles node-level parallelism
    private final ConcurrentNodeExecutor concurrentNodeExecutor;

    private final WorkflowValidator workflowValidator;

    /**
     * @param workflowThreadPool    pool used to run each workflow in its own thread
     * @param concurrentNodeExecutor handles parallel node execution inside a workflow
     * @param workflowValidator      validates workflow structure before execution
     */
    public ConcurrentWorkflowExecutor(
            ExecutorService workflowThreadPool,
            ConcurrentNodeExecutor concurrentNodeExecutor,
            WorkflowValidator workflowValidator) {

        this.workflowThreadPool    = workflowThreadPool;
        this.concurrentNodeExecutor = concurrentNodeExecutor;
        this.workflowValidator      = workflowValidator;
    }

    /**
     * Creates a ready-to-use ConcurrentWorkflowExecutor.
     *
     * @param workflowParallelism max number of workflows running simultaneously
     * @param nodeParallelism     max threads used for parallel nodes inside one workflow
     */
    public static ConcurrentWorkflowExecutor create(
            int workflowParallelism,
            int nodeParallelism) {

        return new ConcurrentWorkflowExecutor(
                Executors.newFixedThreadPool(workflowParallelism),
                new ConcurrentNodeExecutor(
                        new NodeExecutor(),
                        new NodeRouter(new JoinReadinessEvaluator()),
                        nodeParallelism
                ),
                new WorkflowValidator()
        );
    }

    /**
     * Convenience factory with sensible defaults:
     * workflow parallelism = available CPUs,
     * node parallelism     = available CPUs * 2.
     */
    public static ConcurrentWorkflowExecutor create() {
        int cpus = Runtime.getRuntime().availableProcessors();
        return create(cpus, cpus * 2);
    }

    /**
     * Submits a workflow for asynchronous execution.
     *
     * <p>Validation runs on the calling thread before the workflow
     * is handed to the pool — so invalid workflows fail fast without
     * consuming a pool thread.
     *
     * @param workflow workflow to execute
     * @return future that completes when the workflow finishes,
     *         or completes exceptionally if execution fails
     */
    public CompletableFuture<Void> submit(Workflow workflow) {

        // Validate on caller thread — fast, cheap, fails early
        workflowValidator.validate(workflow);

        return CompletableFuture.runAsync(
                () -> concurrentNodeExecutor.execute(workflow),
                workflowThreadPool
        );
    }

    /**
     * Blocks until the supplied workflows all complete.
     *
     * <p>Shorthand for submitting many and waiting:
     * <pre>
     *     executor.executeAll(wf1, wf2, wf3);
     * </pre>
     *
     * @param workflows workflows to execute in parallel
     */
    public void executeAll(Workflow... workflows) {
        CompletableFuture<?>[] futures = new CompletableFuture[workflows.length];
        for (int i = 0; i < workflows.length; i++) {
            futures[i] = submit(workflows[i]);
        }
        CompletableFuture.allOf(futures).join();
    }

    /**
     * Shuts down the workflow thread pool gracefully.
     * Waits up to 60 seconds for in-flight workflows to finish.
     */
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