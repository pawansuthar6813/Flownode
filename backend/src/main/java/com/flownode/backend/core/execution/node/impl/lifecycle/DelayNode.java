package com.flownode.backend.core.execution.node.impl.lifecycle;

import com.flownode.backend.core.exception.SuspendExecutionException;
import com.flownode.backend.core.execution.context.WorkflowExecutionContext;
import com.flownode.backend.core.execution.node.BaseNode;
import com.flownode.backend.core.execution.node.NodeType;

public class DelayNode extends BaseNode {
    private final long delayMillis;

    public DelayNode(long delayMillis, String nodeId) {
        super("DELAY_NODE", nodeId, NodeType.DELAY);
        this.delayMillis = delayMillis;
    }

    @Override
    public NodeType getNodeType() {return NodeType.DELAY; }

    @Override
    protected void process(WorkflowExecutionContext context) {
        if (Boolean.TRUE.equals(context.get(nodeId + "_woken_up"))) {
            return; // Timer fired previously, proceed to next node
        }

        context.getEngineServices().getTimerService().scheduleWakeup(context.getWorkflowId(), nodeId, delayMillis);
        throw new SuspendExecutionException("Yielding execution for delay: " + delayMillis + "ms");
    }
}