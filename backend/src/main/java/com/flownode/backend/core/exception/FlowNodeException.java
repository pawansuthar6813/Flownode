package com.flownode.backend.core.exception;


/**
 * Base exception for all FlowNode runtime failures.
 *
 * <p>All custom exceptions in FlowNode should inherit from this class.
 *
 * @since 2.0
 */


public class FlowNodeException extends RuntimeException {

    public FlowNodeException(String message) {
        super(message);
    }

    public FlowNodeException(String message, Throwable cause) {
        super(message, cause);
    }

}