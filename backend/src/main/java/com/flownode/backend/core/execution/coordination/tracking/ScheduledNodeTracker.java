package com.flownode.backend.core.execution.coordination.tracking;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks nodes that have already been scheduled for execution.
 *
 * <p>Uses ConcurrentHashMap.newKeySet() for thread-safe operation
 * when multiple node threads concurrently try to schedule children
 * of a fan-out node.
 *
 * <p>The key contract: markScheduled() returns true only for the
 * first caller — this is how concurrent fan-in join scheduling is
 * deduplicated without locks.
 *
 * @since 3.1 — concurrent-safe
 */
public class ScheduledNodeTracker {

    private final Set<String> scheduledNodes = ConcurrentHashMap.newKeySet();

    public boolean isScheduled(String nodeId) {
        return scheduledNodes.contains(nodeId);
    }

    /**
     * Atomically marks a node as scheduled.
     *
     * @param nodeId node identifier
     * @return true if this is the first time the node was scheduled
     *         (i.e., the caller won the race and should enqueue it)
     */
    public boolean markScheduled(String nodeId) {
        return scheduledNodes.add(nodeId);
    }
}