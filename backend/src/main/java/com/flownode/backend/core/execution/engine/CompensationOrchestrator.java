package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.workflow.Workflow;
import java.util.List;

/**
 * Runs compensation logic (Saga pattern) in reverse execution order when a workflow fails.
 */
public class CompensationOrchestrator {
    public void compensate(Workflow workflow, WorkflowExecutionContext context) {
        System.out.println("Initiating compensation for workflow: " + workflow.getWorkflowId());

        List<String> executionOrder = context.getExecutionOrder();
        for (int i = executionOrder.size() - 1; i >= 0; i--) {
            String nodeId = executionOrder.get(i);
            Node compensationNode = workflow.getCompensationRegistry().getCompensationNode(nodeId);

            if (compensationNode != null) {
                try {
                    System.out.println("Executing compensation for node: " + nodeId);
                    compensationNode.execute(context);
                } catch (Exception e) {
                    System.err.println("Compensation failed for node " + nodeId + ": " + e.getMessage());
                }
            }
        }
    }
}