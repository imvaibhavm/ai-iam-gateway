package com.aiguard.ai.gateway.provider.http;

import com.aiguard.ai.gateway.provider.ModelRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleProviderTest {
    private HttpServer server;

    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void rejectsJsonNullCompletion() throws Exception {
        var provider = provider("{\"choices\":[{\"message\":{\"content\":null}}]}");
        var error = assertThrows(IllegalStateException.class, () -> provider.generate(request()));
        assertTrue(error.getMessage().contains("null completion"));
    }

    @Test void rejectsMissingAndBlankCompletions() throws Exception {
        var missing = provider("{\"choices\":[{\"message\":{}}]}");
        assertThrows(IllegalStateException.class, () -> missing.generate(request()));
        stop(); server = null;
        var blank = provider("{\"choices\":[{\"message\":{\"content\":\"  \"}}]}");
        assertThrows(IllegalStateException.class, () -> blank.generate(request()));
    }

    @Test void readsTextAndStructuredTextParts() throws Exception {
        var text = provider("{\"choices\":[{\"message\":{\"content\":\"safe\"}}],\"usage\":{}}");
        assertEquals("safe", text.generate(request()).content());
        stop(); server = null;
        var parts = provider("{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"one\"},{\"type\":\"text\",\"text\":\"two\"}]}}]}");
        assertEquals("one\ntwo", parts.generate(request()).content());
    }

    private OpenAiCompatibleProvider provider(String response) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return new OpenAiCompatibleProvider("test", "token", "model",
                "http://127.0.0.1:" + server.getAddress().getPort(), 2) { };
    }

    private ModelRequest request() { return new ModelRequest("r", "prompt", 20, Map.of()); }
}
