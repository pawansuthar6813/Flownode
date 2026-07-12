package com.flownode.backend.core.exception;

/**
 * Thrown when a node cannot be found inside a workflow.
 *
 * @since 2.0
 */


public class NodeNotFoundException extends FlowNodeException {

    public NodeNotFoundException(String nodeId) {
        super("Node not found : " + nodeId);
    }

}