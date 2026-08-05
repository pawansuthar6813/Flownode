package com.flownode.backend.core.event;

import java.util.Map;

public interface EventRegistry {
    void subscribe(String workflowId, String nodeId, String signalName);
    void fireSignal(String workflowId, String nodeId, String signalName, Map<String, Object> payload);
}