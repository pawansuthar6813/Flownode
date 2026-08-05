package com.flownode.backend.core.execution.engine;

import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.node.Node;
import com.flownode.backend.core.persistence.SnapshotManager;
import com.flownode.backend.core.state.NodeState;

public class NodeExecutor {
    private final SnapshotManager snapshotManager;

    public NodeExecutor(SnapshotManager snapshotManager) {
        this.snapshotManager = snapshotManager;
    }

    public void executeNode(Node node, WorkflowExecutionContext context) {
        if (context.getCancellationToken().isCancelled()) {
            return;
        }

        String nodeId = node.getNodeId();

        changeState(nodeId, NodeState.READY, context);
        changeState(nodeId, NodeState.RUNNING, context);

        node.execute(context);

        if (!context.getCancellationToken().isCancelled()) {
            changeState(nodeId, NodeState.COMPLETED, context);
        }
    }

    private void changeState(String nodeId, NodeState state, WorkflowExecutionContext context) {
        context.setNodeState(nodeId, state);
        if (snapshotManager != null) {
            snapshotManager.saveNodeState(context.getWorkflowId(), nodeId, state);
        }
    }
}