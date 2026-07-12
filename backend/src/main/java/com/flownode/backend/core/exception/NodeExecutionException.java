package com.flownode.backend.core.exception;

/**
 * Indicates a failure while executing a node.
 *
 * @since 2.0
 */


public class NodeExecutionException extends FlowNodeException {

    public NodeExecutionException(String message) {
        super(message);
    }

    public NodeExecutionException(String message, Throwable cause) {
        super(message, cause);
    }

}