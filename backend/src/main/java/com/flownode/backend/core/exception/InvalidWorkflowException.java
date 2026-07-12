package com.flownode.backend.core.exception;

/**
 * Indicates an invalid workflow definition.
 *
 * @since 2.0
 */


public class InvalidWorkflowException extends FlowNodeException {

    public InvalidWorkflowException(String message) {
        super(message);
    }

}