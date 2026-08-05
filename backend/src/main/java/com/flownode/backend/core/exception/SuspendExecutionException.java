package com.flownode.backend.core.exception;

/**
 * Thrown by nodes to yield execution and put the workflow into a WAITING state.
 */
public class SuspendExecutionException extends FlowNodeException {
    public SuspendExecutionException(String message) {
        super(message);
    }
}