package com.flownode.backend.core.time;

import com.flownode.backend.core.execution.engine.ConcurrentWorkflowExecutor;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class DefaultTimerService implements TimerService {
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    private ConcurrentWorkflowExecutor executor;

    public void setExecutor(ConcurrentWorkflowExecutor executor) {
        this.executor = executor;
    }

    @Override
    public void scheduleWakeup(String workflowId, String nodeId, long delayMillis) {
        scheduler.schedule(() -> {
            if (executor != null) {
                executor.receiveWakeup(workflowId, nodeId, null);
            }
        }, delayMillis, TimeUnit.MILLISECONDS);
    }
}