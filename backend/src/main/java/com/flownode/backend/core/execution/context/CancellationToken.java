package com.flownode.backend.core.execution.context;

import java.util.concurrent.atomic.AtomicBoolean;

public class CancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public void cancel() {
        cancelled.set(true);
    }

    public void reset() {
        cancelled.set(false);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }
}