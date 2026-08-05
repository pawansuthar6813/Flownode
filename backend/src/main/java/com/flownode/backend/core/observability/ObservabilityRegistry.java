package com.flownode.backend.core.observability;

import java.util.Map;

/**
 * Interface to unify metric collection and distributed tracing.
 */
public interface ObservabilityRegistry {
    void incrementCounter(String name, String... tags);
    void recordLatency(String name, long durationMs, String... tags);
    Object startSpan(String operationName, String workflowId, String nodeId);
    void endSpan(Object span);
    Map<String, String> getTraceContext();
}