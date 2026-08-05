package com.flownode.backend.core.event;

import com.flownode.backend.core.execution.engine.ConcurrentWorkflowExecutor;
import java.util.Map;

public class DefaultEventRegistry implements EventRegistry {
    private ConcurrentWorkflowExecutor executor;

    public void setExecutor(ConcurrentWorkflowExecutor executor) {
        this.executor = executor;
    }

    @Override
    public void subscribe(String workflowId, String nodeId, String signalName) {
        System.out.println("Subscribed Workflow: " + workflowId + " | Node: " + nodeId + " | Signal: " + signalName);
    }

    @Override
    public void fireSignal(String workflowId, String nodeId, String signalName, Map<String, Object> payload) {
        if (executor != null) {
            executor.receiveWakeup(workflowId, nodeId, payload);
        }
    }
}