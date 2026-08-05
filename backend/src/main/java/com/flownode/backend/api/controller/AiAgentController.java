package com.flownode.backend.api.controller;

import com.flownode.backend.api.dto.WorkflowDto.WorkflowRequest;
import com.flownode.backend.api.service.WorkflowService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/agent")
public class AiAgentController {

    private final ChatClient chatClient;
    private final WorkflowService workflowService;

    public AiAgentController(ChatClient chatClient, WorkflowService workflowService) {
        this.chatClient = chatClient;
        this.workflowService = workflowService;
    }

    @PostMapping("/plan")
    public Map<String, String> planAndExecute(@RequestBody Map<String, String> requestBody) {
        String task = requestBody.get("task");
        if (task == null || task.isEmpty()) {
            throw new IllegalArgumentException("Task description is required");
        }

        // Use structured output to generate a workflow
        WorkflowRequest workflowDef = chatClient.prompt()
                .user(u -> u.text("Create a workflow definition to solve this task: {task} " +
                                  "Use AI_TOOL nodes for LLM operations. Ensure there is a START node and END node. " +
                                  "Return only a JSON object matching the WorkflowRequest schema.")
                            .param("task", task))
                .call()
                .entity(WorkflowRequest.class);

        // Ensure workflow has an ID
        if (workflowDef.getId() == null || workflowDef.getId().isEmpty()) {
            workflowDef.setId(UUID.randomUUID().toString());
        }
        if (workflowDef.getName() == null || workflowDef.getName().isEmpty()) {
            workflowDef.setName("AI Generated: " + task.substring(0, Math.min(task.length(), 20)));
        }

        // Submit to engine
        workflowService.submit(workflowDef);

        return Map.of(
                "message", "Workflow generated and submitted successfully",
                "workflowId", workflowDef.getId()
        );
    }
}
