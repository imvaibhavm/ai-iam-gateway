package com.aiguard.ai.gateway.provider;

import com.aiguard.ai.gateway.routing.RoutingDecision;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.time.Clock;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;

class ProviderExecutorTest {
    @Test void fallsBackOnlyToRouterApprovedProvider() {
        ModelProvider failed = provider("primary", true, true);
        ModelProvider fallback = provider("fallback", false, false);
        var result = new ProviderExecutor().execute(new RoutingDecision(failed, "test", List.of(fallback)),
                new ModelRequest("r1", "hello", 10, java.util.Map.of()), false);
        assertTrue(result.fallbackUsed());
        assertEquals("fallback", result.response().provider());
    }
    @Test void rejectsNullResponseAndUsesApprovedFallback() {
        ModelProvider invalid = providerReturning("primary", null);
        ModelProvider fallback = providerReturning("fallback", new ModelResponse("safe", "fallback", "model", 1, 1, 1, 0));
        var result = new ProviderExecutor().execute(new RoutingDecision(invalid, "test", List.of(fallback)),
                new ModelRequest("r2", "hello", 10, java.util.Map.of()), false);
        assertTrue(result.fallbackUsed());
        assertEquals("safe", result.response().content());
    }
    @Test void rejectsLiteralJsonNullArtifact() {
        ModelProvider invalid = providerReturning("primary", new ModelResponse("null", "primary", "model", 1, 1, 1, 0));
        assertThrows(ProviderExecutionException.class, () -> new ProviderExecutor().execute(
                new RoutingDecision(invalid, "test", List.of()),
                new ModelRequest("r3", "hello", 10, java.util.Map.of()), false));
    }
    @Test void doesNotReleaseFailedStreamingAttemptBeforeFallback() {
        ModelProvider invalid = streamingProvider("primary", "null");
        ModelProvider fallback = streamingProvider("fallback", "safe");
        var result = new ProviderExecutor().execute(new RoutingDecision(invalid, "test", List.of(fallback)),
                new ModelRequest("r4", "hello", 10, java.util.Map.of()), true);
        assertTrue(result.fallbackUsed());
        assertEquals("safe", result.response().content());
    }
    @Test void returnsBufferedStreamAsTheOnlyResponseContent() {
        ModelProvider provider = new ModelProvider() {
            public String providerId() { return "primary"; } public String modelId() { return "model"; }
            public boolean cloud() { return true; } public ProviderHealth health() { return ProviderHealth.up(); }
            public ModelResponse generate(ModelRequest r) { return new ModelResponse("unused", "primary", "model", 1, 1, 1, 0); }
            public ModelResponse stream(ModelRequest r, Consumer<String> sink) {
                sink.accept("inspected "); sink.accept("later");
                return new ModelResponse("provider-summary", "primary", "model", 1, 2, 1, 0);
            }
        };
        var result = new ProviderExecutor().execute(new RoutingDecision(provider, "test", List.of()),
                new ModelRequest("r5", "hello", 10, java.util.Map.of()), true);
        assertEquals("inspected later", result.response().content());
    }
    @Test void opensCircuitAfterThreeFailuresAndReportsSkippedAttempt() {
        AtomicInteger calls = new AtomicInteger();
        ModelProvider failed = new ModelProvider() {
            public String providerId() { return "primary"; } public String modelId() { return "model"; }
            public boolean cloud() { return true; } public ProviderHealth health() { return ProviderHealth.up(); }
            public ModelResponse generate(ModelRequest r) { calls.incrementAndGet(); throw new IllegalStateException("down"); }
            public ModelResponse stream(ModelRequest r, Consumer<String> c) { return generate(r); }
        };
        ProviderExecutor executor = new ProviderExecutor();
        RoutingDecision routing = new RoutingDecision(failed, "test", List.of());
        for (int attempt = 0; attempt < 3; attempt++) assertThrows(ProviderExecutionException.class,
                () -> executor.execute(routing, new ModelRequest("r", "hello", 10, java.util.Map.of()), false));
        ProviderExecutionException open = assertThrows(ProviderExecutionException.class,
                () -> executor.execute(routing, new ModelRequest("r", "hello", 10, java.util.Map.of()), false));
        assertEquals(3, calls.get());
        assertEquals(List.of("primary:circuit_open"), open.failures());
    }
    @Test void expiredCooldownStartsAFreshFailureWindow() {
        AtomicInteger calls = new AtomicInteger();
        ModelProvider failed = new ModelProvider() {
            public String providerId() { return "primary"; } public String modelId() { return "model"; }
            public boolean cloud() { return true; } public ProviderHealth health() { return ProviderHealth.up(); }
            public ModelResponse generate(ModelRequest r) { calls.incrementAndGet(); throw new IllegalStateException("down"); }
            public ModelResponse stream(ModelRequest r, Consumer<String> c) { return generate(r); }
        };
        ProviderExecutor executor = new ProviderExecutor(Clock.systemUTC(), Duration.ZERO);
        RoutingDecision routing = new RoutingDecision(failed, "test", List.of());
        for (int attempt = 0; attempt < 5; attempt++) assertThrows(ProviderExecutionException.class,
                () -> executor.execute(routing, new ModelRequest("r", "hello", 10, java.util.Map.of()), false));
        assertEquals(5, calls.get());
    }
    private ModelProvider provider(String id, boolean cloud, boolean fails) {
        return new ModelProvider() {
            public String providerId() { return id; } public String modelId() { return "model"; }
            public boolean cloud() { return cloud; } public ProviderHealth health() { return ProviderHealth.up(); }
            public ModelResponse generate(ModelRequest r) { if (fails) throw new IllegalStateException("down"); return new ModelResponse("ok", id, "model", 1, 1, 1, 0); }
            public ModelResponse stream(ModelRequest r, Consumer<String> c) { return generate(r); }
        };
    }
    private ModelProvider providerReturning(String id, ModelResponse response) {
        return new ModelProvider() {
            public String providerId() { return id; } public String modelId() { return "model"; }
            public boolean cloud() { return true; } public ProviderHealth health() { return ProviderHealth.up(); }
            public ModelResponse generate(ModelRequest r) { return response; }
            public ModelResponse stream(ModelRequest r, Consumer<String> c) { return response; }
        };
    }
    private ModelProvider streamingProvider(String id, String content) {
        return new ModelProvider() {
            public String providerId() { return id; } public String modelId() { return "model"; }
            public boolean cloud() { return true; } public ProviderHealth health() { return ProviderHealth.up(); }
            public ModelResponse generate(ModelRequest r) { return new ModelResponse(content, id, "model", 1, 1, 1, 0); }
            public ModelResponse stream(ModelRequest r, Consumer<String> c) { c.accept(content); return generate(r); }
        };
    }
}
