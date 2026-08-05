package com.flownode.backend.api.service;

import com.flownode.backend.api.dto.WorkflowDto.*;
import com.flownode.backend.core.dsl.WorkflowParser;
import com.flownode.backend.core.event.EventRegistry;
import com.flownode.backend.core.exception.FlowNodeException;
import com.flownode.backend.core.execution.engine.ConcurrentWorkflowExecutor;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.persistence.WorkflowPersistence;
import com.flownode.backend.core.workflow.Workflow;
import com.flownode.backend.core.workflow.WorkflowRegistry;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.ArrayList;

@Service
public class WorkflowService {

    private final ConcurrentWorkflowExecutor executor;
    private final WorkflowParser parser;
    private final WorkflowPersistence persistence;
    private final EventRegistry eventRegistry;
    private final WorkflowRegistry workflowRegistry;

    public WorkflowService(ConcurrentWorkflowExecutor executor,
                           WorkflowParser parser,
                           WorkflowPersistence persistence,
                           EventRegistry eventRegistry,
                           WorkflowRegistry workflowRegistry) {
        this.executor = executor;
        this.parser = parser;
        this.persistence = persistence;
        this.eventRegistry = eventRegistry;
        this.workflowRegistry = workflowRegistry;
    }

    public String submit(WorkflowRequest request) {
        try {
            Workflow workflow = parser.parse(request);
            executor.submit(workflow);
            return workflow.getWorkflowId();
        } catch (Exception e) {
            throw new FlowNodeException("Failed to submit workflow: " + e.getMessage());
        }
    }

    public WorkflowStatusResponse getStatus(String workflowId) {
        WorkflowSnapshot snapshot = persistence.loadSnapshot(workflowId);
        if (snapshot == null) {
            throw new IllegalArgumentException("Workflow snapshot not found for ID: " + workflowId);
        }
        return WorkflowStatusResponse.builder()
                .workflowId(snapshot.getWorkflowId())
                .state(snapshot.getWorkflowState().name())
                .nodeStates(snapshot.getNodeStates())
                .executionOrder(snapshot.getExecutionOrder())
                .contextData(snapshot.getContextData())
                .timestamp(snapshot.getTimestamp())
                .build();
    }

    public void cancel(String workflowId) {
        throw new UnsupportedOperationException("Cancellation is currently not supported via HTTP API");
    }

    public void fireSignal(String workflowId, SignalRequest request) {
        eventRegistry.fireSignal(workflowId, request.getNodeId(), request.getSignalName(), request.getPayload());
    }

    public void resume(String workflowId) {
        WorkflowSnapshot snapshot = persistence.loadSnapshot(workflowId);
        if (snapshot == null) {
            throw new IllegalArgumentException("No durable snapshot found for: " + workflowId);
        }
        // Create an empty workflow object since parser currently only takes WorkflowRequest
        // In a real app we'd load the definition from a DB. We assume the definition is in registry for now.
        Workflow workflow = workflowRegistry.get(workflowId);
        if (workflow == null) {
            throw new IllegalArgumentException("Workflow definition not in registry: " + workflowId);
        }
        executor.resume(workflow, snapshot);
    }

    public WorkflowTraceResponse getTrace(String workflowId) {
        WorkflowSnapshot snapshot = persistence.loadSnapshot(workflowId);
        if (snapshot == null) {
            throw new IllegalArgumentException("Workflow snapshot not found for ID: " + workflowId);
        }

        List<TraceStep> steps = new ArrayList<>();
        // Simplify trace for now using execution order and current states
        // A complete trace would map historical timestamps from history records
        for (String nodeId : snapshot.getExecutionOrder()) {
            steps.add(TraceStep.builder()
                    .nodeId(nodeId)
                    .state(snapshot.getNodeStates().get(nodeId))
                    .build());
        }

        return WorkflowTraceResponse.builder()
                .workflowId(workflowId)
                .steps(steps)
                .build();
    }
}
