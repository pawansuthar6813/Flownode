package com.flownode.backend.core.execution.coordination.tracking;

import java.util.HashSet;
import java.util.Set;

/**
 * Tracks nodes that have already been scheduled for execution.
 *
 * <p>This component prevents duplicate scheduling of the same node,
 * especially when multiple parent branches converge into a join node.
 *
 * <p>Future versions will evolve this tracker into a thread-safe
 * implementation for parallel execution.
 *
 * <p>Responsibilities:
 * <ul>
 *     <li>Prevent duplicate node scheduling.</li>
 *     <li>Support join synchronization.</li>
 *     <li>Prepare for concurrent DAG execution.</li>
 * </ul>
 *
 * @since 2.0
 */
public class ScheduledNodeTracker {

    private final Set<String> scheduledNodes = new HashSet<>();

    /**
     * Returns true if the node has already been scheduled.
     *
     * @param nodeId node identifier
     * @return true if already scheduled
     */
    public boolean isScheduled(String nodeId) {
        return scheduledNodes.contains(nodeId);
    }

    /**
     * Marks a node as scheduled.
     *
     * @param nodeId node identifier
     */
    public void markScheduled(String nodeId) {
        scheduledNodes.add(nodeId);
    }
}
