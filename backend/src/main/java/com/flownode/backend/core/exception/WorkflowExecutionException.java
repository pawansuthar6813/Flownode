package com.flownode.backend.core.exception;


/**
 * Indicates a failure during workflow execution.
 *
 * @since 2.0
 */


public class WorkflowExecutionException extends FlowNodeException {

    public WorkflowExecutionException(String message) {
        super(message);
    }

    public WorkflowExecutionException(String message, Throwable cause) {
        super(message, cause);
    }

}