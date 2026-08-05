package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.event.EventRegistry;
import com.flownode.backend.core.time.TimerService;

public class EngineServices {
    private final TimerService timerService;
    private final EventRegistry eventRegistry;

    public EngineServices(TimerService timerService, EventRegistry eventRegistry) {
        this.timerService = timerService;
        this.eventRegistry = eventRegistry;
    }

    public TimerService getTimerService() { return timerService; }
    public EventRegistry getEventRegistry() { return eventRegistry; }
}