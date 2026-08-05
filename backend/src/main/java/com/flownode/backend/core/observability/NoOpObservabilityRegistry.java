package com.flownode.backend.core.observability;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class NoOpObservabilityRegistry implements ObservabilityRegistry {

    @Override
    public void incrementCounter(String name, String... tags) {
        // No-op
    }

    @Override
    public void recordLatency(String name, long durationMs, String... tags) {
        // No-op
    }

    @Override
    public Object startSpan(String operationName, String workflowId, String nodeId) {
        return new Object();
    }

    @Override
    public void endSpan(Object span) {
        // No-op
    }

    @Override
    public Map<String, String> getTraceContext() {
        return Map.of();
    }
}
