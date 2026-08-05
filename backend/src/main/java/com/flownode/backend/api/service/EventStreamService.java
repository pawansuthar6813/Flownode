package com.flownode.backend.api.service;

import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class EventStreamService {

    // Maps workflowId to a Map of SseEmitters
    private final Map<String, Map<String, SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String workflowId) {
        SseEmitter emitter = new SseEmitter(3600000L); // 1 hour timeout
        String emitterId = java.util.UUID.randomUUID().toString();

        emitters.computeIfAbsent(workflowId, k -> new ConcurrentHashMap<>()).put(emitterId, emitter);

        emitter.onCompletion(() -> removeEmitter(workflowId, emitterId));
        emitter.onTimeout(() -> removeEmitter(workflowId, emitterId));
        emitter.onError((e) -> removeEmitter(workflowId, emitterId));

        return emitter;
    }

    private void removeEmitter(String workflowId, String emitterId) {
        Map<String, SseEmitter> workflowEmitters = emitters.get(workflowId);
        if (workflowEmitters != null) {
            workflowEmitters.remove(emitterId);
            if (workflowEmitters.isEmpty()) {
                emitters.remove(workflowId);
            }
        }
    }

    @EventListener
    public void handleWorkflowUpdate(WorkflowSnapshot snapshot) {
        String workflowId = snapshot.getWorkflowId();
        Map<String, SseEmitter> workflowEmitters = emitters.get(workflowId);
        if (workflowEmitters != null) {
            List<String> deadEmitters = new ArrayList<>();
            workflowEmitters.forEach((id, emitter) -> {
                try {
                    emitter.send(SseEmitter.event()
                            .name("WORKFLOW_UPDATE")
                            .data(snapshot));
                } catch (IOException e) {
                    deadEmitters.add(id);
                }
            });
            deadEmitters.forEach(id -> removeEmitter(workflowId, id));
        }
    }
}
