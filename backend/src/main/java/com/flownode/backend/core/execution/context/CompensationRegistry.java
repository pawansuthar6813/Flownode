package com.flownode.backend.core.execution.context;

import com.flownode.backend.core.execution.node.Node;
import java.util.HashMap;
import java.util.Map;

public class CompensationRegistry {
    private final Map<String, Node> compensations = new HashMap<>();

    public void registerCompensation(String targetNodeId, Node compensationNode) {
        compensations.put(targetNodeId, compensationNode);
    }

    public Node getCompensationNode(String targetNodeId) {
        return compensations.get(targetNodeId);
    }
}