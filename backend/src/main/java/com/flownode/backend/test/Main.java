package com.flownode.backend.test;

import com.flownode.backend.core.execution.config.BackoffStrategy;
import com.flownode.backend.core.execution.config.RetryConfig;
import com.flownode.backend.core.execution.config.TimeoutConfig;
import com.flownode.backend.core.execution.engine.ConcurrentWorkflowExecutor;
import com.flownode.backend.core.execution.engine.WorkflowFailurePolicy;
import com.flownode.backend.core.execution.node.impl.FallbackNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.EndNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.StartNode;
import com.flownode.backend.core.execution.node.impl.task.ScriptTaskNode;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.workflow.Workflow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public class Main {

    static final Logger LOG = Logger.getLogger("FlowNodeReliabilityTest");

    static {
        LOG.setUseParentHandlers(false);
        ConsoleHandler handler = new ConsoleHandler();
        handler.setLevel(Level.ALL);
        handler.setFormatter(new SimpleFormatter());
        LOG.addHandler(handler);
        LOG.setLevel(Level.ALL);
    }

    static final List<TestResult> RESULTS = new ArrayList<>();

    public static void main(String[] args) {
        LOG.info("=======================================================");
        LOG.info("  FlowNode Reliability Layer — Stress Test Suite");
        LOG.info("=======================================================\n");

        ConcurrentWorkflowExecutor executor = ConcurrentWorkflowExecutor.create(8, 16);

        try {
            runSuccessTest("REL-01 : Retry Mechanism Success", executor, rel01_RetrySuccess());
            runFailureTest("REL-02 : Timeout Enforcement", executor, rel02_TimeoutFailure(), "Node timed out");
            runSuccessTest("REL-03 : Fallback Node Activation", executor, rel03_FallbackNode());
            runFailureTest("REL-04 : Compensation (Saga) Rollback", executor, rel04_CompensationSaga(), "Deliberate failure for Saga");
            runFailureTest("REL-05 : Continue On Failure Downstream Propagation", executor, rel05_ContinueOnFailure(), "Task A Failed");
            runSuccessTest("REL-06 : Mega Reliability DAG (Retry + Fallback)", executor, rel06_MegaReliability());
        } finally {
            executor.shutdown();
        }

        printReport();
    }

    static void runSuccessTest(String name, ConcurrentWorkflowExecutor executor, Workflow workflow) {
        LOG.info("\n>>> START: " + name);
        long start = System.currentTimeMillis();
        try {
            executor.submit(workflow).join();
            long elapsed = System.currentTimeMillis() - start;

            if (workflow.getWorkflowState() != WorkflowState.COMPLETED) {
                fail(name, "WorkflowState is " + workflow.getWorkflowState() + " — expected COMPLETED", elapsed);
                return;
            }
            LOG.info("<<< PASS: " + name + "  (" + elapsed + " ms)\n");
            RESULTS.add(new TestResult(name, true, null, elapsed));
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - start;
            fail(name, "Unexpected Failure: " + rootCause(e).getMessage(), elapsed);
        }
    }

    static void runFailureTest(String name, ConcurrentWorkflowExecutor executor, Workflow workflow, String expectedMessage) {
        LOG.info("\n>>> START: " + name);
        long start = System.currentTimeMillis();
        try {
            executor.submit(workflow).join();
            long elapsed = System.currentTimeMillis() - start;
            fail(name, "Workflow completed normally, but was expected to FAIL.", elapsed);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - start;
            Throwable root = rootCause(e);

            if (!chainMessageContains(e, expectedMessage)) {
                fail(name, "Wrong exception surfaced: Expected containing '" + expectedMessage + "', got: " + root.getMessage(), elapsed);
                return;
            }

            if (workflow.getWorkflowState() != WorkflowState.FAILED) {
                fail(name, "Exception surfaced correctly but WorkflowState=" + workflow.getWorkflowState() + " — expected FAILED", elapsed);
                return;
            }

            LOG.info("<<< PASS: " + name + " — exception surfaced, state=FAILED  (" + elapsed + " ms)\n");
            RESULTS.add(new TestResult(name, true, null, elapsed));
        }
    }

    static void fail(String name, String reason, long elapsed) {
        LOG.severe("<<< FAIL: " + name + "\n    Reason: " + reason + "  (" + elapsed + " ms)\n");
        RESULTS.add(new TestResult(name, false, reason, elapsed));
    }

    static Throwable rootCause(Throwable t) {
        Throwable current = t;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    static boolean chainMessageContains(Throwable t, String text) {
        Throwable current = t;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains(text)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    static void sleepMs(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    // ----------------------------------------------------------------
    // REL-01: Tests RetryExecutor with Exponential Backoff
    // Node fails 2 times, succeeds on the 3rd.
    // ----------------------------------------------------------------
    static Workflow rel01_RetrySuccess() {
        Workflow wf = new Workflow("Retry-Success", "wf-rel-01");
        AtomicInteger attemptCounter = new AtomicInteger(0);

        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        ScriptTaskNode retryableTask = new ScriptTaskNode("flaky-task", ctx -> {
            int attempt = attemptCounter.incrementAndGet();
            LOG.fine("[REL-01] Executing flaky-task, attempt: " + attempt);
            if (attempt < 3) {
                throw new RuntimeException("Simulated transient network failure");
            }
            ctx.put("flaky-success", true);
        });

        retryableTask.setRetryConfig(new RetryConfig(
                3,
                Collections.emptySet(),
                new BackoffStrategy.Exponential(10, 2.0)
        ));

        wf.addNode(retryableTask);
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "flaky-task");
        wf.addTransition("flaky-task", "end");

        return wf;
    }

    // ----------------------------------------------------------------
    // REL-02: Tests TimeoutConfig
    // Node sleeps for 200ms, timeout is 50ms. Should fail fast.
    // ----------------------------------------------------------------
    static Workflow rel02_TimeoutFailure() {
        Workflow wf = new Workflow("Timeout-Failure", "wf-rel-02");
        wf.setFailurePolicy(WorkflowFailurePolicy.FAIL_FAST);

        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        ScriptTaskNode slowTask = new ScriptTaskNode("slow-task", ctx -> {
            LOG.fine("[REL-02] Starting slow task...");
            sleepMs(200);
            ctx.put("should-not-reach", true);
        });

        slowTask.setTimeoutConfig(new TimeoutConfig(50, TimeUnit.MILLISECONDS));

        wf.addNode(slowTask);
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "slow-task");
        wf.addTransition("slow-task", "end");

        return wf;
    }

    // ----------------------------------------------------------------
    // REL-03: Tests FallbackNode execution
    // Primary node fails permanently, fallback takes over.
    // ----------------------------------------------------------------
    static Workflow rel03_FallbackNode() {
        Workflow wf = new Workflow("Fallback-Execution", "wf-rel-03");

        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        ScriptTaskNode primaryTask = new ScriptTaskNode("primary-db", ctx -> {
            throw new RuntimeException("Primary DB connection refused");
        });

        ScriptTaskNode fallbackTask = new ScriptTaskNode("fallback-cache", ctx -> {
            LOG.fine("[REL-03] Executing fallback cache read");
            ctx.put("fallback-used", true);
        });

        FallbackNode robustNode = new FallbackNode("data-fetcher", "data-node", primaryTask, fallbackTask);
        wf.addNode(robustNode);

        ScriptTaskNode verifyNode = new ScriptTaskNode("verify", ctx -> {
            if (!Boolean.TRUE.equals(ctx.get("fallback-used"))) {
                throw new IllegalStateException("Fallback was not executed!");
            }
        });
        wf.addNode(verifyNode);
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "data-node");
        wf.addTransition("data-node", "verify");
        wf.addTransition("verify", "end");

        return wf;
    }

    // ----------------------------------------------------------------
    // REL-04: Tests Compensation (Saga Pattern)
    // Nodes A and B succeed, C fails. Reverse compensation executes for B then A.
    // ----------------------------------------------------------------
    static Workflow rel04_CompensationSaga() {
        Workflow wf = new Workflow("Saga-Rollback", "wf-rel-04");
        wf.setFailurePolicy(WorkflowFailurePolicy.COMPENSATE_ON_FAILURE);

        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        ScriptTaskNode taskA = new ScriptTaskNode("book-flight", ctx -> {
            LOG.fine("[REL-04] Flight booked");
            ctx.put("flight", "booked");
        });

        ScriptTaskNode taskB = new ScriptTaskNode("book-hotel", ctx -> {
            LOG.fine("[REL-04] Hotel booked");
            ctx.put("hotel", "booked");
        });

        ScriptTaskNode taskC = new ScriptTaskNode("charge-card", ctx -> {
            LOG.fine("[REL-04] Charging card... Insufficient funds!");
            throw new RuntimeException("Deliberate failure for Saga");
        });

        wf.addNode(taskA);
        wf.addNode(taskB);
        wf.addNode(taskC);
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "book-flight");
        wf.addTransition("book-flight", "book-hotel");
        wf.addTransition("book-hotel", "charge-card");
        wf.addTransition("charge-card", "end");

        // Register Compensations
        wf.getCompensationRegistry().registerCompensation("book-flight", new ScriptTaskNode("cancel-flight", ctx -> {
            LOG.fine("[REL-04] COMPENSATING: Cancelling flight");
            ctx.put("flight", "cancelled");
        }));

        wf.getCompensationRegistry().registerCompensation("book-hotel", new ScriptTaskNode("cancel-hotel", ctx -> {
            LOG.fine("[REL-04] COMPENSATING: Cancelling hotel");
            ctx.put("hotel", "cancelled");
        }));

        return wf;
    }

    // ----------------------------------------------------------------
    // REL-05: Tests Continue On Failure
    // Parallel branches. One fails and propagates FAILED state, the other succeeds.
    // ----------------------------------------------------------------
    static Workflow rel05_ContinueOnFailure() {
        Workflow wf = new Workflow("Continue-On-Failure", "wf-rel-05");
        wf.setFailurePolicy(WorkflowFailurePolicy.CONTINUE_ON_FAILURE);

        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        ScriptTaskNode branchA = new ScriptTaskNode("task-A-fails", ctx -> {
            throw new RuntimeException("Task A Failed");
        });

        ScriptTaskNode branchB = new ScriptTaskNode("task-B-succeeds", ctx -> {
            sleepMs(20);
            LOG.fine("[REL-05] Task B successful");
            ctx.put("task-b-success", true);
        });

        ScriptTaskNode downstreamA = new ScriptTaskNode("downstream-A", ctx -> {
            throw new IllegalStateException("[REL-05] Should not execute, parent failed!");
        });

        ScriptTaskNode merge = new ScriptTaskNode("merge", ctx -> {
            throw new IllegalStateException("[REL-05] Should not execute due to parent FAILED propagation!");
        });

        wf.addNode(branchA);
        wf.addNode(branchB);
        wf.addNode(downstreamA);
        wf.addNode(merge);
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "task-A-fails");
        wf.addTransition("start", "task-B-succeeds");

        wf.addTransition("task-A-fails", "downstream-A");
        wf.addTransition("downstream-A", "merge");
        wf.addTransition("task-B-succeeds", "merge");

        wf.addTransition("merge", "end");

        return wf;
    }

    // ----------------------------------------------------------------
    // REL-06: Mega Reliability DAG
    // Mixes Retries, Fallbacks, and Parallelism under high load.
    // ----------------------------------------------------------------
    static Workflow rel06_MegaReliability() {
        Workflow wf = new Workflow("Mega-Reliability", "wf-rel-06");
        AtomicInteger networkCounter = new AtomicInteger(0);

        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        // Node with heavy retries
        ScriptTaskNode networkNode = new ScriptTaskNode("network-call", ctx -> {
            if (networkCounter.incrementAndGet() < 4) {
                throw new RuntimeException("Network jitter");
            }
        });
        networkNode.setRetryConfig(new RetryConfig(5, Collections.emptySet(), new BackoffStrategy.Fixed(5)));
        wf.addNode(networkNode);

        // Fallback pair running in parallel
        ScriptTaskNode pNode = new ScriptTaskNode("primary", ctx -> { throw new RuntimeException("Dead"); });
        ScriptTaskNode fNode = new ScriptTaskNode("fallback", ctx -> { ctx.put("fallback-hit", true); });
        FallbackNode resilientNode = new FallbackNode("resilient-service", "resilient", pNode, fNode);
        wf.addNode(resilientNode);

        ScriptTaskNode joinNode = new ScriptTaskNode("mega-join", ctx -> {
            if (!Boolean.TRUE.equals(ctx.get("fallback-hit"))) {
                throw new IllegalStateException("Mega DAG fallback failed");
            }
        });
        wf.addNode(joinNode);
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "network-call");
        wf.addTransition("start", "resilient");
        wf.addTransition("network-call", "mega-join");
        wf.addTransition("resilient", "mega-join");
        wf.addTransition("mega-join", "end");

        return wf;
    }

    static void printReport() {
        System.out.println("\n");
        System.out.println("╔══════════════════════════════════════════════════════════════════╗");
        System.out.println("║            FlowNode Reliability Test — Final Report              ║");
        System.out.println("╠══════════════════════════════════════════════════════════════════╣");

        int passed = 0, failed = 0;
        for (TestResult r : RESULTS) {
            String status = r.passed ? "PASS" : "FAIL";
            String line = String.format("║  [%s]  %-45s  %4d ms  ║", status, r.name, r.elapsedMs);
            System.out.println(line);
            if (!r.passed) {
                System.out.println("║         ↳ " + r.reason);
            }
            if (r.passed) passed++; else failed++;
        }

        System.out.println("╠══════════════════════════════════════════════════════════════════╣");
        System.out.printf( "║  Total: %d   Passed: %d   Failed: %d%n", RESULTS.size(), passed, failed);
        System.out.println("╚══════════════════════════════════════════════════════════════════╝");

        if (failed > 0) {
            System.exit(1);
        }
    }

    static class TestResult {
        final String  name;
        final boolean passed;
        final String  reason;
        final long    elapsedMs;

        TestResult(String name, boolean passed, String reason, long elapsedMs) {
            this.name      = name;
            this.passed    = passed;
            this.reason    = reason;
            this.elapsedMs = elapsedMs;
        }
    }
}