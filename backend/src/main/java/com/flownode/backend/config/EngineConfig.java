package com.flownode.backend.config;

import com.flownode.backend.core.dsl.ActionRegistry;
import com.flownode.backend.core.dsl.WorkflowParser;
import com.flownode.backend.core.event.DefaultEventRegistry;
import com.flownode.backend.core.event.EventRegistry;
import com.flownode.backend.core.execution.engine.ConcurrentWorkflowExecutor;
import com.flownode.backend.core.execution.engine.EngineServices;
import com.flownode.backend.core.observability.ObservabilityRegistry;
import com.flownode.backend.core.observability.NoOpObservabilityRegistry;
import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.persistence.WorkflowPersistence;
import com.flownode.backend.core.time.DefaultTimerService;
import com.flownode.backend.core.time.TimerService;
import com.flownode.backend.core.workflow.WorkflowRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class EngineConfig {

    @Bean
    public WorkflowPersistence workflowPersistence(
            com.flownode.backend.core.persistence.jpa.SnapshotRepository snapshotRepository,
            com.flownode.backend.core.persistence.jpa.HistoryRepository historyRepository,
            org.springframework.context.ApplicationEventPublisher eventPublisher) {
        return new com.flownode.backend.core.persistence.jpa.JpaWorkflowPersistence(snapshotRepository, historyRepository, eventPublisher);
    }

    @Bean
    public SnapshotManager snapshotManager(WorkflowPersistence workflowPersistence) {
        return new SnapshotManager(workflowPersistence);
    }

    @Bean
    public WorkflowRegistry workflowRegistry() {
        return new WorkflowRegistry();
    }

    @Bean
    public ActionRegistry actionRegistry() {
        return new ActionRegistry();
    }

    @Bean
    public DefaultTimerService timerService() {
        return new DefaultTimerService();
    }

    @Bean
    public DefaultEventRegistry eventRegistry() {
        return new DefaultEventRegistry();
    }

    @Bean
    public EngineServices engineServices(TimerService timerService, EventRegistry eventRegistry) {
        return new EngineServices(timerService, eventRegistry);
    }

    @Bean
    public ConcurrentWorkflowExecutor concurrentWorkflowExecutor(
            WorkflowRegistry workflowRegistry,
            SnapshotManager snapshotManager,
            EngineServices engineServices,
            ObservabilityRegistry observabilityRegistry,
            DefaultTimerService timerService,
            DefaultEventRegistry eventRegistry) {
        
        ConcurrentWorkflowExecutor executor = ConcurrentWorkflowExecutor.create(
                10, 50, snapshotManager, workflowRegistry, observabilityRegistry
        );
        executor.setEngineServices(engineServices);
        
        timerService.setExecutor(executor);
        eventRegistry.setExecutor(executor);
        
        return executor;
    }

    @Bean
    public org.springframework.ai.chat.client.ChatClient chatClient(org.springframework.ai.chat.client.ChatClient.Builder builder) {
        return builder.build();
    }

    @Bean
    public WorkflowParser workflowParser(ActionRegistry actionRegistry, org.springframework.ai.chat.client.ChatClient chatClient) {
        return new WorkflowParser(actionRegistry, chatClient);
    }
}
