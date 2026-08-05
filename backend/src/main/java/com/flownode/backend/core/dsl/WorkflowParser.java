package com.flownode.backend.core.dsl;

import com.flownode.backend.api.dto.WorkflowDto.*;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.execution.node.impl.FallbackNode;
import com.flownode.backend.core.execution.node.impl.condition.BooleanConditionNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.EndNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.StartNode;
import com.flownode.backend.core.execution.node.impl.lifecycle.DelayNode;
import com.flownode.backend.core.execution.node.impl.task.ScriptTaskNode;
import com.flownode.backend.core.execution.node.impl.task.SignalNode;
import com.flownode.backend.core.workflow.Workflow;

import java.util.HashMap;
import java.util.Map;

/**
 * Converts a JSON WorkflowRequest DTO into an executable DAG Workflow object.
 */
public class WorkflowParser {
    private final ActionRegistry actionRegistry;
    private final org.springframework.ai.chat.client.ChatClient chatClient;

    public WorkflowParser(ActionRegistry actionRegistry, org.springframework.ai.chat.client.ChatClient chatClient) {
        this.actionRegistry = actionRegistry;
        this.chatClient = chatClient;
    }

    public Workflow parse(WorkflowRequest request) {
        Workflow workflow = new Workflow(request.getName(), request.getId());
        workflow.setStartNodeId(request.getStartNodeId());
        if (request.getFailurePolicy() != null) {
            workflow.setFailurePolicy(request.getFailurePolicy());
        }

        Map<String, NodeRequest> nodeDefinitions = new HashMap<>();

        for (NodeRequest nr : request.getNodes()) {
            nodeDefinitions.put(nr.getId(), nr);
            Node node = createNode(nr, workflow);
            workflow.addNode(node);
        }

        for (TransitionRequest tr : request.getTransitions()) {
            NodeRequest sourceDef = nodeDefinitions.get(tr.getFrom());
            if (sourceDef != null && "CONDITION".equals(sourceDef.getType())) {
                workflow.addConditionTransition(tr.getFrom(), tr.getTo(), tr.getToFalse());
            } else {
                workflow.addTransition(tr.getFrom(), tr.getTo());
            }
        }

        return workflow;
    }

    private Node createNode(NodeRequest nr, Workflow workflow) {
        Node node;
        switch (nr.getType().toUpperCase()) {
            case "START":
                node = new StartNode(nr.getId());
                break;
            case "END":
                node = new EndNode(nr.getId());
                break;
            case "SCRIPT":
                node = new ScriptTaskNode(nr.getId(), actionRegistry.get(nr.getActionName()));
                break;
            case "DELAY":
                node = new DelayNode(nr.getDelayMillis() != null ? nr.getDelayMillis() : 0L, nr.getId());
                break;
            case "SIGNAL":
                node = new SignalNode(nr.getSignalName(), nr.getId());
                break;
            case "CONDITION":
                node = new BooleanConditionNode(nr.getId(), nr.getConditionKey());
                break;
            case "FALLBACK":
                ScriptTaskNode primary = new ScriptTaskNode(nr.getPrimaryNodeId(), actionRegistry.get(nr.getPrimaryNodeId()));
                ScriptTaskNode fallback = new ScriptTaskNode(nr.getFallbackNodeId(), actionRegistry.get(nr.getFallbackNodeId()));
                node = new FallbackNode(nr.getId(), nr.getId(), primary, fallback);
                break;
            case "AI_TOOL":
                node = new com.flownode.backend.core.execution.node.impl.task.AiToolNode(nr.getId(), nr.getPromptTemplate(), nr.getOutputKey(), chatClient);
                break;
            case "AI_DECISION":
                node = new com.flownode.backend.core.execution.node.impl.condition.AiDecisionNode(nr.getId(), nr.getPromptTemplate(), chatClient);
                break;
            case "MANUAL_APPROVAL":
                node = new com.flownode.backend.core.execution.node.impl.task.ManualApprovalTaskNode(nr.getId());
                break;
            default:
                throw new IllegalArgumentException("Unknown node type: " + nr.getType());
        }

        if (nr.getCompensationAction() != null) {
            workflow.getCompensationRegistry().registerCompensation(
                    nr.getId(),
                    new ScriptTaskNode("comp-" + nr.getId(), actionRegistry.get(nr.getCompensationAction()))
            );
        }

        return node;
    }
}