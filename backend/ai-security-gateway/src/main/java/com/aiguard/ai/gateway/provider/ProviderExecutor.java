package com.aiguard.ai.gateway.provider;

import com.aiguard.ai.gateway.routing.RoutingDecision;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ProviderExecutor {
    private final Map<String, FailureState> failures = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration cooldown;

    public ProviderExecutor() { this(Clock.systemUTC(), Duration.ofSeconds(60)); }
    ProviderExecutor(Clock clock, Duration cooldown) { this.clock = clock; this.cooldown = cooldown; }

    public ExecutionResult execute(RoutingDecision routing, ModelRequest request, boolean streaming) {
        List<ModelProvider> candidates = new ArrayList<>();
        candidates.add(routing.selected()); candidates.addAll(routing.fallbacks());
        RuntimeException last = null;
        List<String> failureReasons = new ArrayList<>();
        for (ModelProvider provider : candidates) {
            if (circuitOpen(provider.providerId())) {
                failureReasons.add(provider.providerId() + ":circuit_open");
                continue;
            }
            try {
                StringBuilder attemptOutput = new StringBuilder();
                ModelResponse response = streaming ? provider.stream(request, attemptOutput::append) : provider.generate(request);
                response = normalize(provider, response, attemptOutput);
                failures.remove(provider.providerId());
                return new ExecutionResult(response, provider != routing.selected());
            } catch (RuntimeException ex) {
                recordFailure(provider.providerId()); last = ex;
                failureReasons.add(provider.providerId() + ":" + ex.getClass().getSimpleName());
            }
        }
        throw new ProviderExecutionException(failureReasons, last);
    }

    private ModelResponse normalize(ModelProvider provider, ModelResponse response, StringBuilder streamedOutput) {
        if (response == null) {
            throw new IllegalStateException(provider.providerId() + " returned an invalid completion");
        }
        String content = streamedOutput.isEmpty() ? response.content() : streamedOutput.toString();
        if (content == null || content.isBlank() || "null".equalsIgnoreCase(content.trim())) {
            throw new IllegalStateException(provider.providerId() + " returned an invalid completion");
        }
        return new ModelResponse(content, response.provider(), response.model(), response.inputTokens(),
                response.outputTokens(), response.latencyMs(), response.estimatedCostUsd());
    }

    private boolean circuitOpen(String id) {
        FailureState state = failures.get(id);
        if (state == null || state.count < 3) return false;
        if (Instant.now(clock).isBefore(state.lastFailure.plus(cooldown))) return true;
        // Enter half-open with a fresh failure window. A failed probe counts as
        // the first new failure instead of immediately reopening from stale history.
        failures.remove(id, state);
        return false;
    }
    private void recordFailure(String id) {
        failures.compute(id, (key, old) -> new FailureState(old == null ? 1 : old.count + 1, Instant.now(clock)));
    }
    public record ExecutionResult(ModelResponse response, boolean fallbackUsed) { }
    private record FailureState(int count, Instant lastFailure) { }
}
