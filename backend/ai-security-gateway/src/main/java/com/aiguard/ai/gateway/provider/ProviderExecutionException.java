package com.aiguard.ai.gateway.provider;

import java.util.List;

/** Safe provider-attempt summary. It deliberately excludes prompts and response bodies. */
public class ProviderExecutionException extends RuntimeException {
    private final List<String> failures;

    public ProviderExecutionException(List<String> failures, Throwable cause) {
        super("All approved model providers failed", cause);
        this.failures = List.copyOf(failures);
    }

    public List<String> failures() { return failures; }
}
