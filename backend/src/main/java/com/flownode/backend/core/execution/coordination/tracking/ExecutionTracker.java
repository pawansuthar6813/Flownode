package com.flownode.backend.core.execution.coordination.tracking;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks nodes that have already been executed.
 *
 * <p>Uses ConcurrentHashMap.newKeySet() so that parallel node
 * execution threads can check and mark execution state safely.
 *
 * @since 3.1 — concurrent-safe
 */
public class ExecutionTracker {

    private final Set<String> executedNodes = ConcurrentHashMap.newKeySet();

    public boolean isExecuted(String nodeId) {
        return executedNodes.contains(nodeId);
    }

    /**
     * Atomically marks a node as executed.
     *
     * @param nodeId node identifier
     * @return true if this was the first time the node was marked executed
     */
    public boolean markExecuted(String nodeId) {
        return executedNodes.add(nodeId);
    }
}