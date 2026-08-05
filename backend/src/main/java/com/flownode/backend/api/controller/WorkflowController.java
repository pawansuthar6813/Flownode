package com.flownode.backend.api.controller;

import com.flownode.backend.api.dto.WorkflowDto.*;
import com.flownode.backend.api.service.WorkflowService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/workflows")
public class WorkflowController {

    private final WorkflowService workflowService;

    public WorkflowController(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @PostMapping("/submit")
    public ApiResponse<String> submit(@RequestBody WorkflowRequest request) {
        String workflowId = workflowService.submit(request);
        return ApiResponse.ok(workflowId);
    }

    @GetMapping("/{id}/status")
    public ApiResponse<WorkflowStatusResponse> getStatus(@PathVariable("id") String id) {
        return ApiResponse.ok(workflowService.getStatus(id));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> cancel(@PathVariable("id") String id) {
        workflowService.cancel(id);
        return ApiResponse.ok(null);
    }

    @PostMapping("/{id}/signal")
    public ApiResponse<Void> fireSignal(@PathVariable("id") String id, @RequestBody SignalRequest request) {
        workflowService.fireSignal(id, request);
        return ApiResponse.ok(null);
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<Void> approve(@PathVariable("id") String id, @RequestBody Map<String, Object> payload) {
        String nodeId = (String) payload.get("nodeId");
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId is required in approval payload");
        }
        SignalRequest sigReq = SignalRequest.builder()
                .nodeId(nodeId)
                .signalName("APPROVAL")
                .payload(payload)
                .build();
        workflowService.fireSignal(id, sigReq);
        return ApiResponse.ok(null);
    }

    @PostMapping("/{id}/resume")
    public ApiResponse<Void> resume(@PathVariable("id") String id) {
        workflowService.resume(id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}/trace")
    public ApiResponse<WorkflowTraceResponse> getTrace(@PathVariable("id") String id) {
        return ApiResponse.ok(workflowService.getTrace(id));
    }
}
