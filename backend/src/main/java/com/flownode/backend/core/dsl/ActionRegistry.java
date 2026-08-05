package com.flownode.backend.core.dsl;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Maps string names from JSON definitions to actual executable Java code.
 */
public class ActionRegistry {
    private final Map<String, Consumer<WorkflowExecutionContext>> actions = new ConcurrentHashMap<>();

    public void register(String name, Consumer<WorkflowExecutionContext> action) {
        actions.put(name, action);
    }

    public Consumer<WorkflowExecutionContext> get(String name) {
        Consumer<WorkflowExecutionContext> action = actions.get(name);
        if (action == null) {
            throw new IllegalArgumentException("No registered action found for name: " + name);
        }
        return action;
    }
}