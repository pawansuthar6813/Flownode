package com.flownode.backend.core.execution.coordination.tracking;

import java.util.HashSet;
import java.util.Set;

public class ExecutionTracker {

    private final Set<String> executedNodes = new HashSet<>();

    public boolean isExecuted(String nodeId) {
        return executedNodes.contains(nodeId);
    }

    public void markExecuted(String nodeId) {
        executedNodes.add(nodeId);
    }
}
