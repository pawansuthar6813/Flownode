package com.flownode.backend.config;

import com.flownode.backend.core.dsl.ActionRegistry;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;

@Configuration
public class BuiltInActionsConfig {

    private final ActionRegistry actionRegistry;

    public BuiltInActionsConfig(ActionRegistry actionRegistry) {
        this.actionRegistry = actionRegistry;
    }

    @PostConstruct
    public void registerActions() {
        actionRegistry.register("log", context -> {
            System.out.println("Log action executed. Context: " + context.getAll());
        });

        actionRegistry.register("http.get", context -> {
            System.out.println("Mock HTTP GET action executed");
            context.put("http_status", 200);
            context.put("http_response", "mock_response");
        });

        actionRegistry.register("http.post", context -> {
            System.out.println("Mock HTTP POST action executed");
            context.put("http_status", 201);
        });

        actionRegistry.register("ai.complete", context -> {
            // Stub for Phase 5
            System.out.println("Mock AI complete action executed");
            context.put("ai_response", "mock_ai_content");
        });

        actionRegistry.register("ai.decide", context -> {
            // Stub for Phase 5
            System.out.println("Mock AI decide action executed");
            context.put("ai_decision", true);
        });
    }
}
