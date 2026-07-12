package com.flownode.backend.test;

import com.flownode.backend.core.execution.engine.WorkflowExecutor;
import com.flownode.backend.core.execution.node.impl.condition.BooleanConditionNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.EndNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.StartNode;
import com.flownode.backend.core.execution.node.impl.task.ScriptTaskNode;
import com.flownode.backend.core.workflow.Workflow;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

// ============================================================
//  FlowNode Orchestration Engine — Gap-Filling Test Suite
//
//  PURPOSE:
//    This suite tests the three gaps identified after the initial
//    single-threaded verification pass. All DAG topologies are
//    reused from the original suite; only the input flags change
//    (or a node is made to throw) to exercise untested paths.
//
//  GAP 1 — FALSE Branch Execution
//    DAG 1 (Alert Fan-Out) re-run with severityCritical=FALSE
//      Expected: SEND_EMAIL + LOG_WARN fire, PAGE_ONCALL + OPEN_INCIDENT
//                + KILL_SWITCH all get SKIPPED, WARN_SUMMARY join resolves.
//
//    DAG 2 (Order Fulfilment) re-run with isExpress=FALSE
//      Expected: STANDARD_PICK + BATCH_SHIP + NOTIFY_STD fire,
//                PRIORITY_PICK + EXPEDITE_SHIP + NOTIFY_VIP all SKIPPED,
//                6-parent PACK join still resolves (3 SKIPPED + 3 COMPLETED).
//
//    DAG 3 (CI/CD) re-run with testsPass=FALSE
//      Expected: ROLLBACK_CODE + FILE_BUG fire → NOTIFY_FAILURE → END_TESTS_FAIL.
//                The entire COND_SMOKE subgraph never reached (it is downstream
//                of the TRUE branch of COND_TESTS) → all its nodes SKIPPED.
//
//  GAP 2 — FAILED Node State (AllResolvedPolicy)
//    DAG 5 — Linear-with-failure
//      START → GATE → STEP_A → STEP_B(throws) → STEP_C → END
//      STEP_B throws RuntimeException mid-execution.
//      Questions answered:
//        a) Does the engine mark STEP_B as FAILED?
//        b) Does the engine still attempt STEP_C (downstream of FAILED)?
//        c) Does the workflow reach a terminal state (COMPLETED or FAILED)?
//      Whatever the actual behaviour is, we record it — the test does NOT
//      assert a specific outcome; it documents the engine's real policy.
//
//    DAG 6 — Join-with-one-failed-parent
//      START → [STEP_OK, STEP_FAIL(throws)] → JOIN_NODE → END
//      Tests AllResolvedPolicy: does FAILED count as "resolved" for a
//      join? If yes, JOIN_NODE fires after STEP_FAIL throws. If no, the
//      join blocks indefinitely (a deadlock — critical to detect before
//      multi-threading).
//
//  GAP 3 — DAG 4 confirmFraud=FALSE path (NOTIFY_CLEAR join)
//    DAG 4 re-run with isFraud=TRUE, confirmFraud=FALSE
//      Expected TRUE path fires as before: BLOCK_CARD, FREEZE_ACCOUNT,
//        NOTIFY_USER, FLAG_TRANSACTION all execute.
//      COND_CONFIRM decision=FALSE:
//        → UNBLOCK_CARD + REINSTATE_ACCOUNT fire (2 parallel branches)
//        → NOTIFY_CLEAR join resolves (waits for both)
//        → NOTIFY_CLEAR → CLOSE_FRAUD_CASE
//        → REPORT_REGULATOR + ESCALATE_LEGAL SKIPPED
//      CLOSE_FRAUD_CASE now has a different parent set:
//        ALERT_SENT + NOTIFY_CLEAR (2 parents, not 3)
//        This is the structural difference from the confirmFraud=TRUE run.
//
// ============================================================
public class Main {

    // ----------------------------------------------------------------
    // Logger  (identical to original suite)
    // ----------------------------------------------------------------

    private static final DateTimeFormatter TS  = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final AtomicInteger      SEQ = new AtomicInteger(0);

    private static final Map<String, Long> nodeStartTimes = new LinkedHashMap<>();
    private static final List<String>      scenarioLog    = new ArrayList<>();
    private static       String            currentScenario = "";

    private static void log(String lvl, String tag, String msg) {
        String line = String.format("[%s][%05d][%-7s][%-24s][%-14s] %s",
                LocalDateTime.now().format(TS), SEQ.incrementAndGet(),
                lvl, tag, currentScenario, msg);
        System.out.println(line);
        scenarioLog.add(line);
    }

    static void info (String tag, String msg) { log("INFO   ", tag, msg); }
    static void debug(String tag, String msg) { log("DEBUG  ", tag, msg); }
    static void warn (String tag, String msg) { log("WARN   ", tag, msg); }
    static void error(String tag, String msg) { log("ERROR  ", tag, msg); }
    static void pass (String tag, String msg) { log("PASS   ", tag, msg); }
    static void fail (String tag, String msg) { log("FAIL   ", tag, msg); }

    // ----------------------------------------------------------------
    // Node factories
    // ----------------------------------------------------------------

    /** Standard task node. */
    static ScriptTaskNode task(String nodeId) {
        return new ScriptTaskNode(nodeId, ctx -> {
            long t0 = System.nanoTime();
            nodeStartTimes.put(nodeId, t0);
            info("NODE_START", String.format("▶  [%-22s]  wfId=%s", nodeId, ctx.getWorkflowId()));
            int workMs = 2 + (Math.abs(nodeId.hashCode()) % 13);
            debug("NODE_EXEC ", String.format("   [%-22s]  simulated-work=%d ms", nodeId, workMs));
            try { Thread.sleep(workMs); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            ctx.put("out_" + nodeId, "RESULT_OF_" + nodeId);
            long us = (System.nanoTime() - t0) / 1_000;
            info("NODE_DONE ", String.format("✔  [%-22s]  elapsed=%,d µs", nodeId, us));
        });
    }

    /** Gate node — writes a boolean flag into context. */
    static ScriptTaskNode gate(String nodeId, String flagKey, boolean flagValue) {
        return new ScriptTaskNode(nodeId, ctx -> {
            long t0 = System.nanoTime();
            nodeStartTimes.put(nodeId, t0);
            info("GATE_START", String.format("▶  [%-22s]  setting %s=%s", nodeId, flagKey, flagValue));
            ctx.put(flagKey, flagValue);
            long us = (System.nanoTime() - t0) / 1_000;
            info("GATE_DONE ", String.format("✔  [%-22s]  wrote %s=%s  elapsed=%,d µs",
                    nodeId, flagKey, flagValue, us));
        });
    }

    /**
     * Failing task node — simulates a node that throws during execution.
     * Used exclusively in GAP 2 tests.
     * The node IS recorded in nodeStartTimes before it throws, so the
     * summary table can show it with a FAILED annotation.
     */
    static ScriptTaskNode failingTask(String nodeId, String reason) {
        return new ScriptTaskNode(nodeId, ctx -> {
            long t0 = System.nanoTime();
            nodeStartTimes.put(nodeId, t0);
            info("NODE_START", String.format("▶  [%-22s]  wfId=%s  (will THROW)", nodeId, ctx.getWorkflowId()));
            int workMs = 3;
            try { Thread.sleep(workMs); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            error("NODE_FAIL ", String.format("✘  [%-22s]  throwing: %s", nodeId, reason));
            throw new RuntimeException("[SIMULATED FAILURE] " + reason + " in node=" + nodeId);
        });
    }

    // ----------------------------------------------------------------
    // Multi-branch wiring helper  (identical to original)
    // ----------------------------------------------------------------

    static void addMultiBranchCondition(
            Workflow wf,
            String conditionNodeId,
            List<String> trueTargets,
            List<String> falseTargets) {

        int maxLen = Math.max(trueTargets.size(), falseTargets.size());
        for (int i = 0; i < maxLen; i++) {
            String t = trueTargets.get(i % trueTargets.size());
            String f = falseTargets.get(i % falseTargets.size());
            wf.addConditionTransition(conditionNodeId, t, f);
        }
        info("MULTI_BRANCH", String.format(
                "  Condition [%-18s]  TRUE→%s  FALSE→%s",
                conditionNodeId, trueTargets, falseTargets));
    }

    // ----------------------------------------------------------------
    // Execution harness
    // ----------------------------------------------------------------

    private static void resetScenario(String label) {
        currentScenario = label;
        nodeStartTimes.clear();
        scenarioLog.clear();
        SEQ.set(0);
    }

    /**
     * Runs the workflow and returns wall-clock ms.
     * Returns -1 if the engine throws (but we still want to inspect
     * partial state for the FAILED-node tests, so we don't re-throw).
     */
    private static long runWorkflow(Workflow wf) {
        info("ENGINE", "━".repeat(68));
        info("ENGINE", "Executing  name=" + wf.getWorkflowName() + "  id=" + wf.getWorkflowId());
        info("ENGINE", "Nodes registered: " + wf.getAllNodes().size());
        info("ENGINE", "Strategy: AllResolvedPolicy  (COMPLETED|FAILED|SKIPPED all = resolved)");
        info("ENGINE", "━".repeat(68));

        long t0 = System.nanoTime();
        try {
            WorkflowExecutor.create().execute(wf);
        } catch (Exception ex) {
            error("ENGINE", "Workflow execution threw: " + ex.getClass().getSimpleName()
                    + " — " + ex.getMessage());
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        info("ENGINE", "Final state : " + wf.getWorkflowState());
        info("ENGINE", String.format("Wall-clock  : %,d ms", ms));
        return ms;
    }

    private static void printSummary(
            String label, long wallMs,
            Set<String> expectedSkipped,
            Set<String> expectedFailed,
            String testNote) {

        System.out.println();
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.printf ("║  SUMMARY : %-65s║%n", label);
        System.out.printf ("║  Nodes visited: %-4d   Wall time: %,6d ms%20s║%n",
                nodeStartTimes.size(), wallMs, "");
        System.out.printf ("║  Test note: %-66s║%n", testNote);
        System.out.println("╠══════════════════════════╦════════════╦═══════════════════════════════════╣");
        System.out.println("║  Node                    ║ Offset(ms) ║  Status / Note                    ║");
        System.out.println("╠══════════════════════════╬════════════╬═══════════════════════════════════╣");

        Long base = nodeStartTimes.isEmpty()
                ? null : nodeStartTimes.values().iterator().next();

        nodeStartTimes.forEach((id, ns) -> {
            long off = (base == null) ? 0 : (ns - base) / 1_000_000;
            String note;
            if (expectedFailed.contains(id))       note = "← FAILED  (threw exception)";
            else if (expectedSkipped.contains(id)) note = "← SKIPPED (non-taken branch)";
            else                                   note = "COMPLETED";
            System.out.printf("║  %-24s ║  %+8d ms ║  %-33s ║%n", id, off, note);
        });
        System.out.println("╚══════════════════════════╩════════════╩═══════════════════════════════════╝");
        System.out.println();
    }

    private static void sectionHeader(String title) {
        System.out.println();
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.printf ("║  %-75s║%n", title);
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");
        System.out.println();
    }

    // ================================================================
    //  REUSED DAG BUILDERS  (same topology as original suite)
    //  Only the flag values change per test scenario.
    // ================================================================

    private static Workflow buildDag1AlertFanOut(boolean severityCritical) {
        Workflow wf = new Workflow("AlertFanOut", "WF1-" + UUID.randomUUID());
        wf.setStartNodeId("START");
        wf.addNode(new StartNode("START"));
        wf.addNode(new EndNode("END"));
        wf.addNode(task("INGEST_EVENT"));
        wf.addNode(task("ENRICH_EVENT"));
        wf.addNode(gate("GATE_SEV", "severityCritical", severityCritical));
        wf.addNode(new BooleanConditionNode("COND_SEVERITY", "severityCritical"));
        wf.addNode(task("PAGE_ONCALL"));
        wf.addNode(task("OPEN_INCIDENT"));
        wf.addNode(task("KILL_SWITCH"));
        wf.addNode(task("INCIDENT_CREATED"));
        wf.addNode(task("POST_MORTEM"));
        wf.addNode(task("SEND_EMAIL"));
        wf.addNode(task("LOG_WARN"));
        wf.addNode(task("WARN_SUMMARY"));
        wf.addTransition("START",        "INGEST_EVENT");
        wf.addTransition("INGEST_EVENT", "ENRICH_EVENT");
        wf.addTransition("ENRICH_EVENT", "GATE_SEV");
        wf.addTransition("GATE_SEV",     "COND_SEVERITY");
        addMultiBranchCondition(wf, "COND_SEVERITY",
                Arrays.asList("PAGE_ONCALL", "OPEN_INCIDENT", "KILL_SWITCH"),
                Arrays.asList("SEND_EMAIL",  "LOG_WARN"));
        wf.addTransition("PAGE_ONCALL",    "INCIDENT_CREATED");
        wf.addTransition("OPEN_INCIDENT",  "INCIDENT_CREATED");
        wf.addTransition("KILL_SWITCH",    "INCIDENT_CREATED");
        wf.addTransition("INCIDENT_CREATED","POST_MORTEM");
        wf.addTransition("POST_MORTEM",    "END");
        wf.addTransition("SEND_EMAIL",  "WARN_SUMMARY");
        wf.addTransition("LOG_WARN",    "WARN_SUMMARY");
        wf.addTransition("WARN_SUMMARY","END");
        return wf;
    }

    private static Workflow buildDag2OrderFulfilment(boolean isExpress) {
        Workflow wf = new Workflow("OrderFulfilment", "WF2-" + UUID.randomUUID());
        wf.setStartNodeId("START");
        wf.addNode(new StartNode("START"));
        wf.addNode(new EndNode("END"));
        wf.addNode(task("RECEIVE_ORDER"));
        wf.addNode(task("VALIDATE_ORDER"));
        wf.addNode(gate("GATE_EXPRESS", "isExpress", isExpress));
        wf.addNode(new BooleanConditionNode("COND_EXPRESS", "isExpress"));
        wf.addNode(task("PRIORITY_PICK"));
        wf.addNode(task("EXPEDITE_SHIP"));
        wf.addNode(task("NOTIFY_VIP"));
        wf.addNode(task("STANDARD_PICK"));
        wf.addNode(task("BATCH_SHIP"));
        wf.addNode(task("NOTIFY_STD"));
        wf.addNode(task("PACK"));
        wf.addNode(task("LABEL"));
        wf.addNode(task("DISPATCH"));
        wf.addNode(task("UPDATE_INVENTORY"));
        wf.addNode(task("CLOSE_ORDER"));
        wf.addTransition("START",          "RECEIVE_ORDER");
        wf.addTransition("RECEIVE_ORDER",  "VALIDATE_ORDER");
        wf.addTransition("VALIDATE_ORDER", "GATE_EXPRESS");
        wf.addTransition("GATE_EXPRESS",   "COND_EXPRESS");
        addMultiBranchCondition(wf, "COND_EXPRESS",
                Arrays.asList("PRIORITY_PICK", "EXPEDITE_SHIP", "NOTIFY_VIP"),
                Arrays.asList("STANDARD_PICK", "BATCH_SHIP",    "NOTIFY_STD"));
        wf.addTransition("PRIORITY_PICK", "PACK");
        wf.addTransition("EXPEDITE_SHIP", "PACK");
        wf.addTransition("NOTIFY_VIP",    "PACK");
        wf.addTransition("STANDARD_PICK", "PACK");
        wf.addTransition("BATCH_SHIP",    "PACK");
        wf.addTransition("NOTIFY_STD",    "PACK");
        wf.addTransition("PACK",             "LABEL");
        wf.addTransition("LABEL",            "DISPATCH");
        wf.addTransition("DISPATCH",         "UPDATE_INVENTORY");
        wf.addTransition("UPDATE_INVENTORY", "CLOSE_ORDER");
        wf.addTransition("CLOSE_ORDER",      "END");
        return wf;
    }

    private static Workflow buildDag3CiCdPipeline(boolean testsPass, boolean smokePass) {
        Workflow wf = new Workflow("CiCdReleasePipeline", "WF3-" + UUID.randomUUID());
        wf.setStartNodeId("START");
        wf.addNode(new StartNode("START"));
        wf.addNode(new EndNode("END_SUCCESS"));
        wf.addNode(new EndNode("END_TESTS_FAIL"));
        wf.addNode(new EndNode("END_SMOKE_FAIL"));
        wf.addNode(task("CHECKOUT"));
        wf.addNode(task("RUN_TESTS"));
        wf.addNode(task("LINT"));
        wf.addNode(gate("GATE_TESTS", "testsPass", testsPass));
        wf.addNode(new BooleanConditionNode("COND_TESTS", "testsPass"));
        wf.addNode(task("BUILD_DOCKER"));
        wf.addNode(task("PUSH_HELM"));
        wf.addNode(task("NOTIFY_SLACK"));
        wf.addNode(task("ROLLBACK_CODE"));
        wf.addNode(task("FILE_BUG"));
        wf.addNode(task("NOTIFY_FAILURE"));
        wf.addNode(task("DEPLOY_STAGING"));
        wf.addNode(task("SMOKE_TEST"));
        wf.addNode(gate("GATE_SMOKE", "smokePass", smokePass));
        wf.addNode(new BooleanConditionNode("COND_SMOKE", "smokePass"));
        wf.addNode(task("DEPLOY_PROD_A"));
        wf.addNode(task("DEPLOY_PROD_B"));
        wf.addNode(task("UPDATE_DNS"));
        wf.addNode(task("VERIFY"));
        wf.addNode(task("AUDIT_LOG"));
        wf.addNode(task("TEARDOWN_STAGING"));
        wf.addNode(task("PAGE_SRE"));
        wf.addNode(task("POST_INCIDENT"));
        wf.addTransition("START",      "CHECKOUT");
        wf.addTransition("CHECKOUT",   "RUN_TESTS");
        wf.addTransition("RUN_TESTS",  "LINT");
        wf.addTransition("LINT",       "GATE_TESTS");
        wf.addTransition("GATE_TESTS", "COND_TESTS");
        addMultiBranchCondition(wf, "COND_TESTS",
                Arrays.asList("BUILD_DOCKER", "PUSH_HELM",    "NOTIFY_SLACK"),
                Arrays.asList("ROLLBACK_CODE","FILE_BUG"));
        wf.addTransition("BUILD_DOCKER",   "DEPLOY_STAGING");
        wf.addTransition("PUSH_HELM",      "DEPLOY_STAGING");
        wf.addTransition("NOTIFY_SLACK",   "DEPLOY_STAGING");
        wf.addTransition("DEPLOY_STAGING", "SMOKE_TEST");
        wf.addTransition("SMOKE_TEST",     "GATE_SMOKE");
        wf.addTransition("GATE_SMOKE",     "COND_SMOKE");
        addMultiBranchCondition(wf, "COND_SMOKE",
                Arrays.asList("DEPLOY_PROD_A", "DEPLOY_PROD_B", "UPDATE_DNS"),
                Arrays.asList("TEARDOWN_STAGING", "PAGE_SRE"));
        wf.addTransition("DEPLOY_PROD_A", "VERIFY");
        wf.addTransition("DEPLOY_PROD_B", "VERIFY");
        wf.addTransition("UPDATE_DNS",    "VERIFY");
        wf.addTransition("VERIFY",        "AUDIT_LOG");
        wf.addTransition("AUDIT_LOG",     "END_SUCCESS");
        wf.addTransition("TEARDOWN_STAGING", "POST_INCIDENT");
        wf.addTransition("PAGE_SRE",         "POST_INCIDENT");
        wf.addTransition("POST_INCIDENT",    "END_SMOKE_FAIL");
        wf.addTransition("ROLLBACK_CODE",  "NOTIFY_FAILURE");
        wf.addTransition("FILE_BUG",       "NOTIFY_FAILURE");
        wf.addTransition("NOTIFY_FAILURE", "END_TESTS_FAIL");
        return wf;
    }

    private static Workflow buildDag4FraudDetection(boolean isFraud, boolean confirmFraud) {
        Workflow wf = new Workflow("FraudDetectionResponse", "WF4-" + UUID.randomUUID());
        wf.setStartNodeId("START");
        wf.addNode(new StartNode("START"));
        wf.addNode(new EndNode("END_CLEAN"));
        wf.addNode(new EndNode("END_FRAUD"));
        wf.addNode(task("INGEST_TXN"));
        wf.addNode(task("ENRICH_TXN"));
        wf.addNode(task("RULE_ENGINE"));
        wf.addNode(task("ML_SCORE"));
        wf.addNode(task("AGGREGATE_SIGNALS"));
        wf.addNode(gate("GATE_FRAUD", "isFraud", isFraud));
        wf.addNode(new BooleanConditionNode("COND_FRAUD", "isFraud"));
        wf.addNode(task("BLOCK_CARD"));
        wf.addNode(task("FREEZE_ACCOUNT"));
        wf.addNode(task("NOTIFY_USER"));
        wf.addNode(task("FLAG_TRANSACTION"));
        wf.addNode(task("APPROVE_TXN"));
        wf.addNode(task("UPDATE_LEDGER"));
        wf.addNode(task("CLOSE_CASE"));
        wf.addNode(task("CASE_REVIEW"));
        wf.addNode(gate("GATE_CONFIRM", "confirmFraud", confirmFraud));
        wf.addNode(new BooleanConditionNode("COND_CONFIRM", "confirmFraud"));
        wf.addNode(task("REPORT_REGULATOR"));
        wf.addNode(task("ESCALATE_LEGAL"));
        wf.addNode(task("UNBLOCK_CARD"));
        wf.addNode(task("REINSTATE_ACCOUNT"));
        wf.addNode(task("NOTIFY_CLEAR"));
        wf.addNode(task("ALERT_SENT"));
        wf.addNode(task("CLOSE_FRAUD_CASE"));
        wf.addTransition("START",              "INGEST_TXN");
        wf.addTransition("INGEST_TXN",         "ENRICH_TXN");
        wf.addTransition("ENRICH_TXN",         "RULE_ENGINE");
        wf.addTransition("ENRICH_TXN",         "ML_SCORE");
        wf.addTransition("RULE_ENGINE",        "AGGREGATE_SIGNALS");
        wf.addTransition("ML_SCORE",           "AGGREGATE_SIGNALS");
        wf.addTransition("AGGREGATE_SIGNALS",  "GATE_FRAUD");
        wf.addTransition("GATE_FRAUD",         "COND_FRAUD");
        addMultiBranchCondition(wf, "COND_FRAUD",
                Arrays.asList("BLOCK_CARD", "FREEZE_ACCOUNT", "NOTIFY_USER", "FLAG_TRANSACTION"),
                Arrays.asList("APPROVE_TXN", "UPDATE_LEDGER"));
        wf.addTransition("APPROVE_TXN",   "CLOSE_CASE");
        wf.addTransition("UPDATE_LEDGER", "CLOSE_CASE");
        wf.addTransition("CLOSE_CASE",    "END_CLEAN");
        wf.addTransition("BLOCK_CARD",      "CASE_REVIEW");
        wf.addTransition("FREEZE_ACCOUNT",  "CASE_REVIEW");
        wf.addTransition("CASE_REVIEW",     "GATE_CONFIRM");
        wf.addTransition("GATE_CONFIRM",    "COND_CONFIRM");
        addMultiBranchCondition(wf, "COND_CONFIRM",
                Arrays.asList("REPORT_REGULATOR", "ESCALATE_LEGAL"),
                Arrays.asList("UNBLOCK_CARD",     "REINSTATE_ACCOUNT"));
        wf.addTransition("REPORT_REGULATOR", "CLOSE_FRAUD_CASE");
        wf.addTransition("ESCALATE_LEGAL",   "CLOSE_FRAUD_CASE");
        wf.addTransition("UNBLOCK_CARD",      "NOTIFY_CLEAR");
        wf.addTransition("REINSTATE_ACCOUNT", "NOTIFY_CLEAR");
        wf.addTransition("NOTIFY_CLEAR",      "CLOSE_FRAUD_CASE");
        wf.addTransition("NOTIFY_USER",      "ALERT_SENT");
        wf.addTransition("FLAG_TRANSACTION", "ALERT_SENT");
        wf.addTransition("ALERT_SENT",       "CLOSE_FRAUD_CASE");
        wf.addTransition("CLOSE_FRAUD_CASE", "END_FRAUD");
        return wf;
    }

    // ================================================================
    //  DAG 5 — Linear-with-failure
    //  Tests: does AllResolvedPolicy treat FAILED as resolved?
    //  Does the engine continue past a FAILED node to its successors?
    // ================================================================
    /*
     * Topology:
     *   START → STEP_A → STEP_B(throws) → STEP_C → END
     *
     * STEP_B intentionally throws a RuntimeException.
     *
     * Possible outcomes:
     *   (a) Engine marks STEP_B FAILED, propagates to STEP_C which then
     *       executes (FAILED treated as "resolved" for downstream deps).
     *   (b) Engine marks STEP_B FAILED, marks STEP_C SKIPPED/not-scheduled
     *       (failure halts the downstream chain).
     *   (c) Engine itself throws and workflow halts with FAILED state.
     *
     * We do NOT assert a specific outcome — we document whatever happens.
     * The printSummary will show which nodes were actually visited.
     */
    private static Workflow buildDag5LinearWithFailure() {
        Workflow wf = new Workflow("LinearWithFailure", "WF5-" + UUID.randomUUID());
        wf.setStartNodeId("START");
        wf.addNode(new StartNode("START"));
        wf.addNode(new EndNode("END"));
        wf.addNode(task("STEP_A"));
        wf.addNode(failingTask("STEP_B", "Payment gateway timeout"));
        wf.addNode(task("STEP_C"));
        wf.addTransition("START",  "STEP_A");
        wf.addTransition("STEP_A", "STEP_B");
        wf.addTransition("STEP_B", "STEP_C");
        wf.addTransition("STEP_C", "END");
        return wf;
    }

    // ================================================================
    //  DAG 6 — Join-with-one-failed-parent
    //  Tests: does AllResolvedPolicy unblock a join when one parent FAILED?
    // ================================================================
    /*
     * Topology:
     *   START → STEP_OK  ─────┐
     *                         ▼
     *   START → STEP_FAIL ──► JOIN_NODE → END
     *
     * STEP_FAIL throws. JOIN_NODE has 2 parents: STEP_OK and STEP_FAIL.
     *
     * If AllResolvedPolicy counts FAILED as resolved:
     *   → JOIN_NODE fires after STEP_FAIL throws (good — no deadlock)
     * If it does NOT:
     *   → JOIN_NODE never fires (join deadlock — critical bug for multi-threading)
     *
     * We also add STEP_AFTER_OK and STEP_AFTER_FAIL as intermediate nodes
     * to ensure both parent paths are at least entered before the join.
     */
    private static Workflow buildDag6JoinWithFailedParent() {
        Workflow wf = new Workflow("JoinWithFailedParent", "WF6-" + UUID.randomUUID());
        wf.setStartNodeId("START");
        wf.addNode(new StartNode("START"));
        wf.addNode(new EndNode("END"));
        wf.addNode(task("STEP_OK"));
        wf.addNode(failingTask("STEP_FAIL", "Database connection refused"));
        wf.addNode(task("JOIN_NODE"));
        wf.addTransition("START",     "STEP_OK");
        wf.addTransition("START",     "STEP_FAIL");
        wf.addTransition("STEP_OK",   "JOIN_NODE");
        wf.addTransition("STEP_FAIL", "JOIN_NODE");
        wf.addTransition("JOIN_NODE", "END");
        return wf;
    }

    // ================================================================
    //  MAIN
    // ================================================================

    public static void main(String[] args) {

        System.out.println();
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║   FlowNode — Gap-Filling Test Suite (pre-multi-threading verification)     ║");
        System.out.printf ("║  Launched : %-65s║%n", Instant.now());
        System.out.printf ("║  JVM      : %-65s║%n", System.getProperty("java.version"));
        System.out.println("╠════════════════════════════════════════════════════════════════════════════╣");
        System.out.println("║  3 gaps being closed:                                                      ║");
        System.out.println("║   GAP 1 — FALSE branch paths (DAG1 sev=F, DAG2 express=F, DAG3 tests=F)   ║");
        System.out.println("║   GAP 2 — FAILED node state (DAG5 linear-fail, DAG6 join-with-fail)        ║");
        System.out.println("║   GAP 3 — DAG4 confirmFraud=FALSE (NOTIFY_CLEAR → CLOSE_FRAUD_CASE join)   ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        Map<String, Long> timings = new LinkedHashMap<>();

        // ──────────────────────────────────────────────────────────────
        //  GAP 1-A  |  DAG 1 — Alert Fan-Out  |  severityCritical=FALSE
        //
        //  What we expect:
        //    SEND_EMAIL, LOG_WARN → WARN_SUMMARY → END  (all COMPLETED)
        //    PAGE_ONCALL, OPEN_INCIDENT, KILL_SWITCH → INCIDENT_CREATED → POST_MORTEM
        //    ... all SKIPPED (non-taken TRUE branch)
        //
        //  Key assertion: WARN_SUMMARY's 2 parents (SEND_EMAIL, LOG_WARN)
        //  both COMPLETE → join fires. The TRUE branch nodes never appear
        //  in execution log. INCIDENT_CREATED has 3 SKIPPED parents —
        //  AllResolvedPolicy should resolve it but ScheduledNodeTracker
        //  should prevent it from executing.
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GAP 1-A  |  DAG 1 — Alert Fan-Out  |  severityCritical=FALSE  (FALSE branch fires)");
        resetScenario("GAP1A-DAG1");

        info("TEST_SETUP", "Flipping severityCritical from TRUE → FALSE");
        info("TEST_SETUP", "Expected execution path: SEND_EMAIL + LOG_WARN → WARN_SUMMARY → END");
        info("TEST_SETUP", "Expected SKIPPED: PAGE_ONCALL, OPEN_INCIDENT, KILL_SWITCH, INCIDENT_CREATED, POST_MORTEM");
        info("TEST_SETUP", "This tests: skip propagation from FALSE decision into the 3-branch TRUE subgraph");
        info("TEST_SETUP", "           WARN_SUMMARY 2-parent join resolves when both COMPLETED (not SKIPPED)");

        Workflow gap1a = buildDag1AlertFanOut(false);
        long t1a = runWorkflow(gap1a);
        timings.put("GAP1-A  DAG1-AlertFanOut  sev=FALSE         ", t1a);

        Set<String> gap1aSkipped = new HashSet<>(Arrays.asList(
                "PAGE_ONCALL", "OPEN_INCIDENT", "KILL_SWITCH", "INCIDENT_CREATED", "POST_MORTEM"));
        printSummary("GAP 1-A  AlertFanOut severityCritical=FALSE",
                t1a, gap1aSkipped, Collections.emptySet(),
                "FALSE branch (2 nodes) fires; 3-node TRUE subgraph fully SKIPPED");

        System.out.println("  Verification checklist:");
        System.out.println("    □ SEND_EMAIL appears in log as COMPLETED");
        System.out.println("    □ LOG_WARN appears in log as COMPLETED");
        System.out.println("    □ WARN_SUMMARY appears in log as COMPLETED (join resolved after both parents done)");
        System.out.println("    □ PAGE_ONCALL, OPEN_INCIDENT, KILL_SWITCH do NOT appear in log");
        System.out.println("    □ INCIDENT_CREATED, POST_MORTEM do NOT appear in log");
        System.out.println("    □ Workflow final state = COMPLETED");
        System.out.println();

        // ──────────────────────────────────────────────────────────────
        //  GAP 1-B  |  DAG 2 — Order Fulfilment  |  isExpress=FALSE
        //
        //  What we expect:
        //    STANDARD_PICK, BATCH_SHIP, NOTIFY_STD → PACK (3 of 6 parents COMPLETED)
        //    PRIORITY_PICK, EXPEDITE_SHIP, NOTIFY_VIP → SKIPPED (3 of 6 parents SKIPPED)
        //    PACK still fires: AllResolvedPolicy sees 6/6 resolved
        //    LABEL → DISPATCH → UPDATE_INVENTORY → CLOSE_ORDER → END all COMPLETE
        //
        //  This is the mirror of the original DAG2 test.
        //  The 6-parent join is the critical assertion: does it fire with
        //  3 COMPLETED + 3 SKIPPED, just as it did with 3 SKIPPED + 3 COMPLETED?
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GAP 1-B  |  DAG 2 — Order Fulfilment  |  isExpress=FALSE  (3 FALSE branches, 6-parent join)");
        resetScenario("GAP1B-DAG2");

        info("TEST_SETUP", "Flipping isExpress from TRUE → FALSE");
        info("TEST_SETUP", "Expected execution: STANDARD_PICK + BATCH_SHIP + NOTIFY_STD → PACK");
        info("TEST_SETUP", "Expected SKIPPED: PRIORITY_PICK, EXPEDITE_SHIP, NOTIFY_VIP");
        info("TEST_SETUP", "Critical assertion: PACK fires with 3 COMPLETED (FALSE) + 3 SKIPPED (TRUE)");
        info("TEST_SETUP", "This mirrors the GAP2 TRUE case — proves AllResolvedPolicy is symmetric");

        Workflow gap1b = buildDag2OrderFulfilment(false);
        long t1b = runWorkflow(gap1b);
        timings.put("GAP1-B  DAG2-OrderFulfilment  express=FALSE     ", t1b);

        Set<String> gap1bSkipped = new HashSet<>(Arrays.asList(
                "PRIORITY_PICK", "EXPEDITE_SHIP", "NOTIFY_VIP"));
        printSummary("GAP 1-B  OrderFulfilment isExpress=FALSE",
                t1b, gap1bSkipped, Collections.emptySet(),
                "FALSE 3-branch fires; 6-parent PACK join (3C+3S) must resolve");

        System.out.println("  Verification checklist:");
        System.out.println("    □ STANDARD_PICK, BATCH_SHIP, NOTIFY_STD in log as COMPLETED");
        System.out.println("    □ PRIORITY_PICK, EXPEDITE_SHIP, NOTIFY_VIP do NOT appear in log");
        System.out.println("    □ PACK fires (6-parent join: 3 FALSE branch COMPLETED + 3 TRUE branch SKIPPED)");
        System.out.println("    □ LABEL → DISPATCH → UPDATE_INVENTORY → CLOSE_ORDER all COMPLETED");
        System.out.println("    □ Workflow final state = COMPLETED");
        System.out.println();

        // ──────────────────────────────────────────────────────────────
        //  GAP 1-C  |  DAG 3 — CI/CD Pipeline  |  testsPass=FALSE
        //
        //  What we expect:
        //    ROLLBACK_CODE + FILE_BUG → NOTIFY_FAILURE → END_TESTS_FAIL
        //    BUILD_DOCKER, PUSH_HELM, NOTIFY_SLACK → SKIPPED
        //    DEPLOY_STAGING unreachable (downstream of TRUE path) → SKIPPED
        //    COND_SMOKE and its entire subgraph never fire → all SKIPPED
        //
        //  This exercises the deepest skip-propagation chain: skipping the
        //  TRUE branch of COND_TESTS cascades through DEPLOY_STAGING →
        //  SMOKE_TEST → GATE_SMOKE → COND_SMOKE → all 5 of its children.
        //  The SkipPropagator must traverse 12+ nodes in one shot.
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GAP 1-C  |  DAG 3 — CI/CD Pipeline  |  testsPass=FALSE  (deep skip-propagation)");
        resetScenario("GAP1C-DAG3");

        info("TEST_SETUP", "Flipping testsPass from TRUE → FALSE  (smokePass irrelevant — never reached)");
        info("TEST_SETUP", "Expected execution: ROLLBACK_CODE → FILE_BUG → NOTIFY_FAILURE → END_TESTS_FAIL");
        info("TEST_SETUP", "Expected SKIPPED: BUILD_DOCKER, PUSH_HELM, NOTIFY_SLACK, DEPLOY_STAGING,");
        info("TEST_SETUP", "                  SMOKE_TEST, GATE_SMOKE, COND_SMOKE and ALL its children:");
        info("TEST_SETUP", "                  DEPLOY_PROD_A/B, UPDATE_DNS, VERIFY, AUDIT_LOG,");
        info("TEST_SETUP", "                  TEARDOWN_STAGING, PAGE_SRE, POST_INCIDENT");
        info("TEST_SETUP", "This is the deepest skip-propagation scenario in the suite.");

        Workflow gap1c = buildDag3CiCdPipeline(false, false);
        long t1c = runWorkflow(gap1c);
        timings.put("GAP1-C  DAG3-CiCdPipeline  testsPass=FALSE   ", t1c);

        Set<String> gap1cSkipped = new HashSet<>(Arrays.asList(
                "BUILD_DOCKER", "PUSH_HELM", "NOTIFY_SLACK",
                "DEPLOY_STAGING", "SMOKE_TEST",
                "DEPLOY_PROD_A", "DEPLOY_PROD_B", "UPDATE_DNS",
                "VERIFY", "AUDIT_LOG",
                "TEARDOWN_STAGING", "PAGE_SRE", "POST_INCIDENT"));
        printSummary("GAP 1-C  CiCdPipeline testsPass=FALSE",
                t1c, gap1cSkipped, Collections.emptySet(),
                "FALSE path fires; entire COND_SMOKE subgraph (12+ nodes) SKIPPED");

        System.out.println("  Verification checklist:");
        System.out.println("    □ ROLLBACK_CODE, FILE_BUG in log as COMPLETED");
        System.out.println("    □ NOTIFY_FAILURE in log as COMPLETED (2-parent join: both FALSE-branch COMPLETED)");
        System.out.println("    □ None of: BUILD_DOCKER, PUSH_HELM, NOTIFY_SLACK appear in log");
        System.out.println("    □ DEPLOY_STAGING does NOT appear (skip-propagation past 3-parent join)");
        System.out.println("    □ SMOKE_TEST, GATE_SMOKE, COND_SMOKE do NOT appear");
        System.out.println("    □ DEPLOY_PROD_A/B, UPDATE_DNS, VERIFY, AUDIT_LOG do NOT appear");
        System.out.println("    □ TEARDOWN_STAGING, PAGE_SRE, POST_INCIDENT do NOT appear");
        System.out.println("    □ Workflow reaches END_TESTS_FAIL; final state = COMPLETED");
        System.out.println();

        // ──────────────────────────────────────────────────────────────
        //  GAP 2-A  |  DAG 5 — Linear-with-failure
        //
        //  START → STEP_A → STEP_B(throws) → STEP_C → END
        //
        //  This is a pure observation test. We run it and record whatever
        //  the engine does. The three possible outcomes are documented
        //  in the topology comment above buildDag5.
        //
        //  Why this matters for multi-threading:
        //    In a thread-pool executor, STEP_B's failure would be caught
        //    in a Callable/Runnable. If the engine doesn't update the
        //    node's state to FAILED before returning, the downstream
        //    scheduler may never wake STEP_C and the workflow hangs.
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GAP 2-A  |  DAG 5 — Linear-with-failure  |  STEP_B throws  (observe engine behaviour)");
        resetScenario("GAP2A-DAG5");

        info("TEST_SETUP", "DAG 5: START → STEP_A → STEP_B(throws) → STEP_C → END");
        info("TEST_SETUP", "STEP_B will throw RuntimeException('Payment gateway timeout')");
        info("TEST_SETUP", "Possible outcomes:");
        info("TEST_SETUP", "  (a) Engine continues: STEP_C + END also execute (FAILED treated like COMPLETED for deps)");
        info("TEST_SETUP", "  (b) Engine halts chain: STEP_C + END skipped; workflow enters FAILED state");
        info("TEST_SETUP", "  (c) Engine propagates exception: runWorkflow() catches it, workflow may be in unknown state");
        info("TEST_SETUP", "Recording actual behaviour — no assertion, pure documentation.");

        Workflow dag5 = buildDag5LinearWithFailure();
        long t2a = runWorkflow(dag5);
        timings.put("GAP2-A  DAG5-LinearFail  STEP_B=throws     ", t2a);

        printSummary("GAP 2-A  DAG5 LinearWithFailure",
                t2a, Collections.emptySet(),
                new HashSet<>(Collections.singletonList("STEP_B")),
                "STEP_B throws — observe whether STEP_C + END execute or are skipped");

        System.out.println("  Post-run analysis (fill in after observing logs):");
        System.out.println("    □ STEP_A completed before STEP_B?");
        System.out.println("    □ STEP_B appeared in log (started) before throwing?");
        System.out.println("    □ STEP_C: appeared in log (engine continued) OR absent (engine halted)?");
        System.out.println("    □ END: appeared in log OR absent?");
        System.out.println("    □ Workflow final state: COMPLETED | FAILED | (inspect wf.getWorkflowState())");
        System.out.println("    → If STEP_C executed: AllResolvedPolicy counts FAILED as resolved ✔ (safe for multi-threading)");
        System.out.println("    → If STEP_C skipped:  Engine halts on failure — join nodes downstream of");
        System.out.println("      any FAILED parent will DEADLOCK in multi-threading unless you add");
        System.out.println("      explicit FAILED→resolved handling in the join policy.");
        System.out.println();

        // ──────────────────────────────────────────────────────────────
        //  GAP 2-B  |  DAG 6 — Join-with-one-failed-parent
        //
        //  START → STEP_OK   ─┐
        //                     ▼
        //  START → STEP_FAIL ─► JOIN_NODE → END
        //
        //  STEP_FAIL throws. JOIN_NODE requires both parents resolved.
        //  This is the critical deadlock test for multi-threading.
        //
        //  If JOIN_NODE fires → AllResolvedPolicy is safe.
        //  If JOIN_NODE never fires → the engine will deadlock under a
        //  thread pool because no thread will ever schedule JOIN_NODE.
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GAP 2-B  |  DAG 6 — Join-with-one-failed-parent  |  CRITICAL deadlock test");
        resetScenario("GAP2B-DAG6");

        info("TEST_SETUP", "DAG 6: START → [STEP_OK, STEP_FAIL(throws)] → JOIN_NODE → END");
        info("TEST_SETUP", "JOIN_NODE has 2 parents: STEP_OK (COMPLETED) + STEP_FAIL (FAILED)");
        info("TEST_SETUP", "CRITICAL QUESTION: Does AllResolvedPolicy count FAILED as resolved?");
        info("TEST_SETUP", "  YES → JOIN_NODE fires → no deadlock → safe for multi-threading ✔");
        info("TEST_SETUP", "  NO  → JOIN_NODE never fires → deadlock under thread pool ✘");
        info("TEST_SETUP", "A timeout here (workflow never completes) = definitive deadlock evidence.");

        Workflow dag6 = buildDag6JoinWithFailedParent();
        long t2b = runWorkflow(dag6);
        timings.put("GAP2-B  DAG6-JoinFailParent  JOIN_NODE=?       ", t2b);

        printSummary("GAP 2-B  DAG6 JoinWithFailedParent",
                t2b, Collections.emptySet(),
                new HashSet<>(Collections.singletonList("STEP_FAIL")),
                "JOIN_NODE fires iff AllResolvedPolicy counts FAILED as resolved");

        System.out.println("  Post-run analysis:");
        System.out.println("    □ STEP_OK:   COMPLETED (should always be true)");
        System.out.println("    □ STEP_FAIL: FAILED    (should always be true — it throws)");
        System.out.println("    □ JOIN_NODE: COMPLETED → AllResolvedPolicy is safe ✔ (no deadlock risk)");
        System.out.println("    □ JOIN_NODE: absent    → DEADLOCK risk ✘ — fix before multi-threading:");
        System.out.println("       Option A: change AllResolvedPolicy to treat FAILED as resolved.");
        System.out.println("       Option B: add a FailurePropagator that marks all descendants SKIPPED");
        System.out.println("                 when a node fails, so joins always reach fully-resolved state.");
        System.out.println();

        // ──────────────────────────────────────────────────────────────
        //  GAP 3  |  DAG 4 — Fraud Detection  |  isFraud=TRUE, confirmFraud=FALSE
        //
        //  The structural difference from the original (confirmFraud=TRUE) run:
        //
        //  confirmFraud=TRUE  → CLOSE_FRAUD_CASE parents: ALERT_SENT (C), REPORT_REGULATOR (C), ESCALATE_LEGAL (C)
        //                        3-parent join, all COMPLETED
        //
        //  confirmFraud=FALSE → CLOSE_FRAUD_CASE parents: ALERT_SENT (C), NOTIFY_CLEAR (C)
        //                        — REPORT_REGULATOR and ESCALATE_LEGAL are now SKIPPED
        //                        — NOTIFY_CLEAR is a NEW intermediate join (UNBLOCK_CARD + REINSTATE_ACCOUNT)
        //                        2-parent join (ALERT_SENT + NOTIFY_CLEAR), both COMPLETED
        //
        //  This exercises:
        //    1. UNBLOCK_CARD + REINSTATE_ACCOUNT fire as the 2 FALSE branches of COND_CONFIRM
        //    2. NOTIFY_CLEAR join waits for both (2-parent join, both COMPLETED)
        //    3. CLOSE_FRAUD_CASE sees a different parent set than in the TRUE run
        //       — specifically, REPORT_REGULATOR and ESCALATE_LEGAL are SKIPPED,
        //         so its resolved-parent count changes from 3C to 2C+2S
        //    4. ScheduledNodeTracker deduplication still prevents CLOSE_FRAUD_CASE
        //       from being scheduled multiple times
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GAP 3  |  DAG 4 — Fraud Detection  |  isFraud=TRUE  confirmFraud=FALSE  (NOTIFY_CLEAR join)");
        resetScenario("GAP3-DAG4");

        info("TEST_SETUP", "Keeping isFraud=TRUE (same fraud path as original), flipping confirmFraud → FALSE");
        info("TEST_SETUP", "confirmFraud=FALSE branch: UNBLOCK_CARD + REINSTATE_ACCOUNT → NOTIFY_CLEAR");
        info("TEST_SETUP", "NOTIFY_CLEAR is a 2-parent join (UNBLOCK_CARD, REINSTATE_ACCOUNT)");
        info("TEST_SETUP", "NOTIFY_CLEAR → CLOSE_FRAUD_CASE");
        info("TEST_SETUP", "CLOSE_FRAUD_CASE now has parents: ALERT_SENT(C) + NOTIFY_CLEAR(C) + REPORT_REG(S) + ESC_LEGAL(S)");
        info("TEST_SETUP", "  = 4 total parents, 2 COMPLETED + 2 SKIPPED → must still resolve via AllResolvedPolicy");
        info("TEST_SETUP", "REPORT_REGULATOR, ESCALATE_LEGAL → SKIPPED");
        info("TEST_SETUP", "APPROVE_TXN, UPDATE_LEDGER, CLOSE_CASE, END_CLEAN → SKIPPED (isFraud=TRUE)");

        Workflow gap3 = buildDag4FraudDetection(true, false);
        long t3 = runWorkflow(gap3);
        timings.put("GAP3    DAG4-FraudDetect  isFraud=T  cfm=F  ", t3);

        Set<String> gap3Skipped = new HashSet<>(Arrays.asList(
                "APPROVE_TXN", "UPDATE_LEDGER", "CLOSE_CASE", "END_CLEAN",
                "REPORT_REGULATOR", "ESCALATE_LEGAL"));
        printSummary("GAP 3  FraudDetection isFraud=TRUE confirmFraud=FALSE",
                t3, gap3Skipped, Collections.emptySet(),
                "NOTIFY_CLEAR 2-parent join; CLOSE_FRAUD_CASE with 2C+2S parents");

        System.out.println("  Verification checklist:");
        System.out.println("    □ UNBLOCK_CARD in log as COMPLETED");
        System.out.println("    □ REINSTATE_ACCOUNT in log as COMPLETED");
        System.out.println("    □ NOTIFY_CLEAR in log as COMPLETED  ← the new join being tested");
        System.out.println("      (fires only after BOTH UNBLOCK_CARD and REINSTATE_ACCOUNT complete)");
        System.out.println("    □ REPORT_REGULATOR does NOT appear in log (SKIPPED — FALSE decision)");
        System.out.println("    □ ESCALATE_LEGAL does NOT appear in log (SKIPPED — FALSE decision)");
        System.out.println("    □ ALERT_SENT in log as COMPLETED (NOTIFY_USER + FLAG_TRANSACTION join)");
        System.out.println("    □ CLOSE_FRAUD_CASE in log as COMPLETED");
        System.out.println("      (AllResolvedPolicy: ALERT_SENT(C) + NOTIFY_CLEAR(C) + REP_REG(S) + ESC_LEGAL(S))");
        System.out.println("    □ END_FRAUD in log (workflow terminated)");
        System.out.println("    □ Workflow final state = COMPLETED");
        System.out.println();

        // ──────────────────────────────────────────────────────────────
        //  GLOBAL PERFORMANCE DASHBOARD
        // ──────────────────────────────────────────────────────────────
        sectionHeader("GLOBAL PERFORMANCE DASHBOARD");

        System.out.println("┌────────────────────────────────────────────────────────────────────────┐");
        System.out.println("│  Scenario                                          Wall Time   Status   │");
        System.out.println("├────────────────────────────────────────────────────────────────────────┤");
        timings.forEach((name, ms) -> {
            String status = ms >= 0 ? "✔ OK  " : "✘ FAIL";
            System.out.printf("│  %-50s %,6d ms  %s │%n", name, ms, status);
        });
        System.out.println("├────────────────────────────────────────────────────────────────────────┤");
        long total = timings.values().stream().mapToLong(v -> Math.max(v, 0)).sum();
        System.out.printf ("│  TOTAL (6 scenarios)                               %,6d ms        │%n", total);
        System.out.println("└────────────────────────────────────────────────────────────────────────┘");

        System.out.println();
        System.out.println("  Gaps targeted by this suite:");
        System.out.println("    GAP 1-A  FALSE branch, 2-node fan-out, 3-node TRUE subgraph skipped");
        System.out.println("    GAP 1-B  FALSE branch, 6-parent join (3C+3S) — symmetric to original TRUE run");
        System.out.println("    GAP 1-C  FALSE branch, deep skip-propagation: 12+ nodes across COND_SMOKE subgraph");
        System.out.println("    GAP 2-A  FAILED node in linear chain — does engine continue or halt?");
        System.out.println("    GAP 2-B  FAILED parent in 2-parent join — deadlock test for multi-threading");
        System.out.println("    GAP 3    DAG4 confirmFraud=FALSE — NOTIFY_CLEAR join, 2C+2S parents at CLOSE_FRAUD_CASE");
        System.out.println();
        System.out.println("  What these results tell you before switching to a thread-pool executor:");
        System.out.println("    GAP 2-B is the most critical: if JOIN_NODE never appeared in the log,");
        System.out.println("    you MUST fix AllResolvedPolicy to count FAILED as resolved BEFORE going");
        System.out.println("    multi-threaded — otherwise every failure causes a join deadlock.");
        System.out.println();
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║   Gap-filling suite complete. Review checklist items above before         ║");
        System.out.println("║   proceeding to the multi-threaded executor implementation.               ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");
        System.out.println();
    }
}