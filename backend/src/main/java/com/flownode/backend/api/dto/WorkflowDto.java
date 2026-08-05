package com.flownode.backend.api.dto;

import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.execution.engine.WorkflowFailurePolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.util.List;
import java.util.Map;

public class WorkflowDto {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "The main request object used to define and execute a new workflow.")
    public static class WorkflowRequest {
        @Schema(description = "Human-readable name of the workflow", example = "OrderProcessingFlow")
        private String name;
        @Schema(description = "Optional unique identifier. If omitted, a UUID will be generated.", example = "wf-12345")
        private String id;
        @Schema(description = "The ID of the first node to execute", example = "startNode")
        private String startNodeId;
        @Schema(description = "How the workflow handles unhandled node failures", example = "FAIL_WORKFLOW")
        private WorkflowFailurePolicy failurePolicy;
        @Schema(description = "List of nodes that make up the workflow execution graph")
        private List<NodeRequest> nodes;
        @Schema(description = "List of directed edges connecting the nodes")
        private List<TransitionRequest> transitions;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "Defines a single operational step (Node) in the workflow.")
    public static class NodeRequest {
        @Schema(description = "Unique identifier for this node within the workflow", example = "processPaymentNode")
        private String id;
        @Schema(description = "The node execution type (e.g., ACTION, CONDITION, AI_TOOL, WAIT)", example = "ACTION")
        private String type;
        @Schema(description = "For ACTION types: The name of the registered Action class to execute", example = "processPaymentAction")
        private String actionName;
        @Schema(description = "For CONDITION types: The context key to evaluate", example = "isPaymentSuccessful")
        private String conditionKey;
        @Schema(description = "For WAIT types: How long to pause execution", example = "5000")
        private Long delayMillis;
        @Schema(description = "For SIGNAL types: The name of the external signal to wait for", example = "PAYMENT_CONFIRMATION")
        private String signalName;
        @Schema(description = "For COMPENSATION: The action to run if this node is rolled back", example = "refundPaymentAction")
        private String compensationAction;
        @Schema(description = "For RETRY types: The target node to wrap with retry logic", example = "flakyNetworkNode")
        private String primaryNodeId;
        @Schema(description = "For RETRY/FALLBACK types: The node to execute if all retries fail", example = "alertAdminNode")
        private String fallbackNodeId;
        @Schema(description = "For AI types: The system prompt template for the LLM", example = "Summarize this text: {{inputText}}")
        private String promptTemplate;
        @Schema(description = "For AI types: The context key to store the LLM output", example = "summaryResult")
        private String outputKey;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "Defines a directed edge (transition) between two nodes.")
    public static class TransitionRequest {
        @Schema(description = "The ID of the origin node", example = "checkInventoryNode")
        private String from;
        @Schema(description = "The ID of the destination node (or true branch for conditions)", example = "chargeCardNode")
        private String to;
        @Schema(description = "For CONDITION types: The ID of the destination node if the condition is false", example = "cancelOrderNode")
        private String toFalse;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "The current execution status and state of a workflow.")
    public static class WorkflowStatusResponse {
        @Schema(description = "The unique workflow execution ID", example = "wf-550e8400-e29b-41d4-a716-446655440000")
        private String workflowId;
        @Schema(description = "The current high-level state of the workflow", example = "COMPLETED")
        private String state;
        @Schema(description = "A mapping of node IDs to their individual execution states")
        private Map<String, NodeState> nodeStates;
        @Schema(description = "The chronological order in which nodes were executed")
        private List<String> executionOrder;
        @Schema(description = "The current global data context of the workflow", example = "{\"orderId\": \"123\", \"status\": \"paid\"}")
        private Map<String, Object> contextData;
        @Schema(description = "Unix epoch timestamp of when this status was generated", example = "1719000000000")
        private long timestamp;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "Payload used to send an external signal to a waiting or paused workflow node.")
    public static class SignalRequest {
        @Schema(description = "The ID of the node currently waiting for the signal", example = "humanApprovalNode")
        private String nodeId;
        @Schema(description = "The specific name of the signal being triggered", example = "APPROVED")
        private String signalName;
        @Schema(description = "Dynamic JSON data to inject into the workflow's global context", example = "{\"reviewer\": \"admin_user\", \"comments\": \"Approved for release\"}")
        private Map<String, Object> payload;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "Standard envelope for all API responses.")
    public static class ApiResponse<T> {
        @Schema(description = "Indicates if the API call was successful", example = "true")
        private boolean success;
        @Schema(description = "The actual response payload")
        private T data;
        @Schema(description = "Error message if the call failed", example = "null")
        private String error;
        @Schema(description = "Unix epoch timestamp of the response", example = "1719000000000")
        private long timestamp;

        public static <T> ApiResponse<T> ok(T data) {
            return ApiResponse.<T>builder().success(true).data(data).timestamp(System.currentTimeMillis()).build();
        }

        public static <T> ApiResponse<T> error(String error) {
            return ApiResponse.<T>builder().success(false).error(error).timestamp(System.currentTimeMillis()).build();
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "Detailed execution trace for debugging a completed workflow.")
    public static class WorkflowTraceResponse {
        @Schema(description = "The unique workflow execution ID", example = "wf-12345")
        private String workflowId;
        @Schema(description = "Total wall-clock time the workflow took to execute", example = "1500")
        private long totalDurationMs;
        @Schema(description = "Detailed list of every step executed")
        private List<TraceStep> steps;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @Schema(description = "A single step within a workflow trace.")
    public static class TraceStep {
        @Schema(description = "The ID of the executed node", example = "processPaymentNode")
        private String nodeId;
        @Schema(description = "The final state of this node", example = "COMPLETED")
        private NodeState state;
        @Schema(description = "Unix epoch timestamp of when this node started executing", example = "1719000000000")
        private long startedAt;
        @Schema(description = "Time taken to execute this specific node", example = "45")
        private long durationMs;
        @Schema(description = "Number of execution attempts (including retries)", example = "1")
        private int attempts;
        @Schema(description = "Error message if the node failed", example = "null")
        private String error;
        @Schema(description = "Reason for retry if applicable", example = "null")
        private String retryReason;
    }
}
