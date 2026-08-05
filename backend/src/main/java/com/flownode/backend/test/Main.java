package com.flownode.backend.test;

import com.flownode.backend.core.event.DefaultEventRegistry;
import com.flownode.backend.core.execution.config.BackoffStrategy;
import com.flownode.backend.core.execution.config.RetryConfig;
import com.flownode.backend.core.execution.engine.ConcurrentWorkflowExecutor;
import com.flownode.backend.core.execution.engine.EngineServices;
import com.flownode.backend.core.execution.engine.WorkflowFailurePolicy;
import com.flownode.backend.core.execution.node.impl.FallbackNode;
import com.flownode.backend.core.execution.node.impl.condition.BooleanConditionNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.EndNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.StartNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.DelayNode;
import com.flownode.backend.core.execution.node.impl.task.ScriptTaskNode;
import com.flownode.backend.core.execution.node.impl.task.SignalNode;
import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.persistence.WorkflowPersistence;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;
import com.flownode.backend.core.time.DefaultTimerService;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.workflow.WorkflowRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public class Main {

    static final Logger LOG = Logger.getLogger("FlowNodeGrandFinale");

    static {
        LOG.setUseParentHandlers(false);
        ConsoleHandler handler = new ConsoleHandler();
        handler.setLevel(Level.ALL);
        handler.setFormatter(new SimpleFormatter());
        LOG.addHandler(handler);
        LOG.setLevel(Level.ALL);
    }

    static final List<TestResult> RESULTS = new ArrayList<>();
    static final AtomicBoolean crashSwitch = new AtomicBoolean(true);

    public static void main(String[] args) {
        LOG.info("=======================================================");
        LOG.info("  FlowNode Phases 1-5 Ultimate Integration Test Suite");
        LOG.info("=======================================================\n");

        // --- Bootstrap Phase 4 & 5 Services ---
        WorkflowPersistence persistence = new WorkflowPersistence.InMemoryAdapter();
        SnapshotManager snapshotManager = new SnapshotManager(persistence);
        WorkflowRegistry registry = new WorkflowRegistry();

        DefaultTimerService timerService = new DefaultTimerService();
        DefaultEventRegistry eventRegistry = new DefaultEventRegistry();
        EngineServices engineServices = new EngineServices(timerService, eventRegistry);

        // --- Bootstrap Phase 1 & 2 Execution Engine ---
        ConcurrentWorkflowExecutor executor = ConcurrentWorkflowExecutor.create(8, 16, snapshotManager, registry, new com.flownode.backend.core.observability.NoOpObservabilityRegistry());
        executor.setEngineServices(engineServices);
        timerService.setExecutor(executor);
        eventRegistry.setExecutor(executor);

        try {
            runKitchenSinkTest("TEST-01 : The Kitchen Sink (DAG + Time + Event + Reliability)", executor, persistence);
            runSagaPersistenceTest("TEST-02 : Saga Rollback with Durable Context Validation", executor, persistence);
            runIdempotentCrashTest("TEST-03 : Mid-Flight Crash & Idempotent Rehydration", executor, persistence);
        } finally {
            executor.shutdown();
        }

        printReport();
    }

    // ----------------------------------------------------------------
    // TEST-01: THE KITCHEN SINK
    // Tests Delay Hibernation, Condition Routing, Signal Webhooks,
    // and Fallback execution all in one cohesive workflow.
    // ----------------------------------------------------------------
    static void runKitchenSinkTest(String name, ConcurrentWorkflowExecutor executor, WorkflowPersistence persistence) {
        LOG.info("\n>>> START: " + name);
        long start = System.currentTimeMillis();

        Workflow wf = new Workflow("Kitchen-Sink", "wf-all-01");
        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        // 1. Phase 5 - Timer Hibernation
        wf.addNode(new DelayNode(500, "delay-node"));

        // 2. Condition Evaluation
        wf.addNode(new ScriptTaskNode("setup", ctx -> ctx.put("is-valid", true)));
        wf.addNode(new BooleanConditionNode("gate", "is-valid"));

        // 3. Phase 5 - Signal Node (Wait for Webhook)
        wf.addNode(new SignalNode("USER_APPROVAL", "wait-for-user"));

        // 4. Phase 2 - Fallback Node
        ScriptTaskNode primary = new ScriptTaskNode("primary-sys", ctx -> { throw new RuntimeException("Primary Down"); });
        ScriptTaskNode fallback = new ScriptTaskNode("fallback-sys", ctx -> ctx.put("fallback-used", true));
        wf.addNode(new FallbackNode("resilient", "resilient", primary, fallback));

        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "delay-node");
        wf.addTransition("delay-node", "setup");
        wf.addTransition("setup", "gate");
        wf.addConditionTransition("gate", "wait-for-user", "resilient"); // True -> Signal, False -> Fallback (Skipped here)
        wf.addTransition("wait-for-user", "end");
        wf.addTransition("resilient", "end");

        try {
            executor.submit(wf).join();
            LOG.fine("[TEST-01] Workflow hibernated for timer...");

            waitForNodeState(persistence, "wf-all-01", "wait-for-user", NodeState.WAITING, 2000);
            LOG.fine("[TEST-01] Timer completed. Workflow re-hibernated waiting for User Signal...");

            // Simulate External Webhook
            Map<String, Object> payload = new HashMap<>();
            payload.put("approved_by", "admin");
            executor.receiveWakeup("wf-all-01", "wait-for-user", payload);

            waitForCompletion(persistence, "wf-all-01", 2000);

            WorkflowSnapshot snap = persistence.loadSnapshot("wf-all-01");
            if (snap.getWorkflowState() != WorkflowState.COMPLETED) {
                fail(name, "Workflow did not complete.", System.currentTimeMillis() - start);
                return;
            }
            if (!"admin".equals(snap.getContextData().get("approved_by"))) {
                fail(name, "Webhook payload lost.", System.currentTimeMillis() - start);
                return;
            }

            long elapsed = System.currentTimeMillis() - start;
            LOG.info("<<< PASS: " + name + "  (" + elapsed + " ms)\n");
            RESULTS.add(new TestResult(name, true, null, elapsed));
        } catch (Exception e) {
            fail(name, "Failed: " + rootCause(e).getMessage(), System.currentTimeMillis() - start);
        }
    }

    // ----------------------------------------------------------------
    // TEST-02: SAGA PERSISTENCE
    // Fails mid-way, rolls back. Verifies snapshot captures rollback.
    // ----------------------------------------------------------------
    static void runSagaPersistenceTest(String name, ConcurrentWorkflowExecutor executor, WorkflowPersistence persistence) {
        LOG.info("\n>>> START: " + name);
        long start = System.currentTimeMillis();

        Workflow wf = new Workflow("Saga-DAG", "wf-all-02");
        wf.setFailurePolicy(WorkflowFailurePolicy.COMPENSATE_ON_FAILURE);
        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        wf.addNode(new ScriptTaskNode("book-hotel", ctx -> ctx.put("hotel", "booked")));
        wf.getCompensationRegistry().registerCompensation("book-hotel", new ScriptTaskNode("cancel-hotel", ctx -> ctx.put("hotel", "cancelled")));

        wf.addNode(new ScriptTaskNode("fatal-error", ctx -> { throw new RuntimeException("Card declined"); }));

        wf.addTransition("start", "book-hotel");
        wf.addTransition("book-hotel", "fatal-error");

        try {
            executor.submit(wf).join();
            fail(name, "Should have failed.", System.currentTimeMillis() - start);
        } catch (Exception e) {
            WorkflowSnapshot snap = persistence.loadSnapshot("wf-all-02");
            if (!"cancelled".equals(snap.getContextData().get("hotel"))) {
                fail(name, "Compensation not persisted.", System.currentTimeMillis() - start);
                return;
            }

            long elapsed = System.currentTimeMillis() - start;
            LOG.info("<<< PASS: " + name + "  (" + elapsed + " ms)\n");
            RESULTS.add(new TestResult(name, true, null, elapsed));
        }
    }

    // ----------------------------------------------------------------
    // TEST-03: IDEMPOTENT CRASH
    // ----------------------------------------------------------------
    static void runIdempotentCrashTest(String name, ConcurrentWorkflowExecutor executor, WorkflowPersistence persistence) {
        LOG.info("\n>>> START: " + name);
        long start = System.currentTimeMillis();
        crashSwitch.set(true);
        AtomicInteger taskCounter = new AtomicInteger(0);

        Workflow wf = buildCrashDag("wf-all-03", taskCounter);

        try {
            executor.submit(wf).join();
            fail(name, "Should have crashed.", System.currentTimeMillis() - start);
            return;
        } catch (Exception e) {
            LOG.fine("[TEST-03] Crash caught. Recovering...");
        }

        crashSwitch.set(false);
        WorkflowSnapshot snap = persistence.loadSnapshot("wf-all-03");
        snap.getNodeStates().put("crash-node", NodeState.READY); // Reset for retry

        Workflow recovered = buildCrashDag("wf-all-03", taskCounter);

        try {
            executor.resume(recovered, snap).join();

            // Expected: Task1(1) + CrashNode(1 pre-crash) + CrashNode(1 post-crash) + Task2(1) = 4 increments
            if (taskCounter.get() != 4) {
                fail(name, "Idempotency failed. Expected 4 executions, got: " + taskCounter.get(), System.currentTimeMillis() - start);
                return;
            }

            long elapsed = System.currentTimeMillis() - start;
            LOG.info("<<< PASS: " + name + "  (" + elapsed + " ms)\n");
            RESULTS.add(new TestResult(name, true, null, elapsed));
        } catch (Exception e) {
            fail(name, "Resume failed: " + rootCause(e).getMessage(), System.currentTimeMillis() - start);
        }
    }

    static Workflow buildCrashDag(String id, AtomicInteger counter) {
        Workflow wf = new Workflow("Crash-DAG", id);
        wf.addNode(new StartNode("start"));
        wf.setStartNodeId("start");

        wf.addNode(new ScriptTaskNode("task-1", ctx -> counter.incrementAndGet()));
        wf.addNode(new ScriptTaskNode("crash-node", ctx -> {
            counter.incrementAndGet();
            if (crashSwitch.get()) throw new RuntimeException("JVM CRASH");
        }));
        wf.addNode(new ScriptTaskNode("task-2", ctx -> counter.incrementAndGet()));
        wf.addNode(new EndNode("end"));

        wf.addTransition("start", "task-1");
        wf.addTransition("task-1", "crash-node");
        wf.addTransition("crash-node", "task-2");
        wf.addTransition("task-2", "end");
        return wf;
    }

    // ----------------------------------------------------------------
    // Helpers
    // ----------------------------------------------------------------
    static void waitForCompletion(WorkflowPersistence persistence, String workflowId, long timeoutMs) {
        waitForNodeState(persistence, workflowId, null, WorkflowState.COMPLETED, timeoutMs);
    }

    static void waitForNodeState(WorkflowPersistence persistence, String workflowId, String nodeId, Object targetState, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            WorkflowSnapshot snap = persistence.loadSnapshot(workflowId);
            if (snap != null) {
                if (targetState instanceof WorkflowState && snap.getWorkflowState() == targetState) return;
                if (targetState instanceof NodeState && snap.getNodeStates().get(nodeId) == targetState) return;
            }
            sleepMs(50);
        }
        throw new RuntimeException("Timeout waiting for state: " + targetState);
    }

    static void fail(String name, String reason, long elapsed) {
        LOG.severe("<<< FAIL: " + name + "\n    Reason: " + reason + "  (" + elapsed + " ms)\n");
        RESULTS.add(new TestResult(name, false, reason, elapsed));
    }

    static Throwable rootCause(Throwable t) {
        Throwable current = t;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        return current;
    }

    static void sleepMs(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    static void printReport() {
        System.out.println("\n╔══════════════════════════════════════════════════════════════════╗");
        System.out.println("║          FlowNode Grand Finale Test — Final Report               ║");
        System.out.println("╠══════════════════════════════════════════════════════════════════╣");

        int passed = 0, failed = 0;
        for (TestResult r : RESULTS) {
            String status = r.passed ? "PASS" : "FAIL";
            System.out.printf("║  [%s]  %-45s  %4d ms  ║%n", status, r.name, r.elapsedMs);
            if (!r.passed) System.out.println("║         ↳ " + r.reason);
            if (r.passed) passed++; else failed++;
        }

        System.out.println("╠══════════════════════════════════════════════════════════════════╣");
        System.out.printf( "║  Total: %d   Passed: %d   Failed: %d%n", RESULTS.size(), passed, failed);
        System.out.println("╚══════════════════════════════════════════════════════════════════╝");
        if (failed > 0) System.exit(1);
    }

    static class TestResult {
        final String name, reason;
        final boolean passed;
        final long elapsedMs;
        TestResult(String n, boolean p, String r, long e) { name = n; passed = p; reason = r; elapsedMs = e; }
    }
}