package com.flownode.backend.api.controller;

import com.flownode.backend.api.service.EventStreamService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/workflows")
public class WorkflowStreamController {

    private final EventStreamService eventStreamService;

    public WorkflowStreamController(EventStreamService eventStreamService) {
        this.eventStreamService = eventStreamService;
    }

    @GetMapping(value = "/{id}/stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamWorkflowEvents(@PathVariable("id") String id) {
        return eventStreamService.subscribe(id);
    }
}
