package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.state.NodeState;


/**
 * Responsible for executing an individual node within a workflow execution.
 *
 * <p>This class manages the lifecycle of a single node by:
 * <ul>
 *     <li>Updating node execution state in the execution context.</li>
 *     <li>Invoking the node's execution logic.</li>
 *     <li>Recording completion status.</li>
 * </ul>
 *
 * <p>NodeExecutor is intentionally concerned only with the execution of a
 * single node. It does not perform graph traversal, routing decisions,
 * or workflow-level coordination.
 *
 * <p>Future responsibilities may include:
 * <ul>
 *     <li>Retry policies</li>
 *     <li>Timeout handling</li>
 *     <li>Metrics collection</li>
 *     <li>Tracing and observability</li>
 *     <li>Compensation logic</li>
 *     <li>Failure handling</li>
 * </ul>
 */


public class NodeExecutor {

    public void executeNode(
            Node node,
            WorkflowExecutionContext context) {

        String nodeId = node.getNodeId();

        context.setNodeState(nodeId, NodeState.READY);

        context.setNodeState(nodeId, NodeState.RUNNING);

        try {
            node.execute(context);
            context.setNodeState(nodeId, NodeState.COMPLETED);
        } catch (Exception e) {
            context.setNodeState(nodeId, NodeState.FAILED);
        }
    }
}
