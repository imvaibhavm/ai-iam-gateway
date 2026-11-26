package com.aiguard.ai.gateway.provider.http;

import com.aiguard.ai.gateway.provider.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.function.Consumer;

public abstract class OpenAiCompatibleProvider implements ModelProvider {
    private final String id, token, model, baseUrl;
    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    protected OpenAiCompatibleProvider(String id, String token, String model, String baseUrl, int timeoutSeconds) {
        this.id = id; this.token = token; this.model = model; this.baseUrl = baseUrl;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(timeoutSeconds)).build();
    }
    public String providerId() { return id; }
    public String modelId() { return model; }
    public boolean cloud() { return true; }
    public ProviderHealth health() { return token == null || token.isBlank() ? ProviderHealth.down(id + " token missing") : ProviderHealth.up(); }

    public ModelResponse generate(ModelRequest request) {
        long start = System.nanoTime();
        try {
            ObjectNode payload = mapper.createObjectNode();
            payload.put("model", model);
            payload.putArray("messages").addObject().put("role", "user").put("content", request.prompt());
            payload.put("max_tokens", request.maxTokens());
            customizePayload(payload);
            String body = mapper.writeValueAsString(payload);
            HttpRequest http = request(body);
            HttpResponse<String> response = client.send(http, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) throw new IllegalStateException(id + " HTTP " + response.statusCode());
            JsonNode json = mapper.readTree(response.body());
            String content = completionText(json.at("/choices/0/message/content"));
            long in = json.at("/usage/prompt_tokens").asLong(0), out = json.at("/usage/completion_tokens").asLong(0);
            return new ModelResponse(content, id, model, in, out, elapsed(start), 0.0);
        } catch (Exception e) { throw new IllegalStateException(id + " invocation failed: " + e.getMessage(), e); }
    }

    public ModelResponse stream(ModelRequest request, Consumer<String> onToken) {
        ModelResponse response = generate(request);
        onToken.accept(response.content());
        return response;
    }

    protected HttpRequest request(String body) {
        return HttpRequest.newBuilder().uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofSeconds(45)).header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    /** Provider-specific, non-secret request options. */
    protected void customizePayload(ObjectNode payload) { }

    private String completionText(JsonNode content) {
        if (content == null || content.isMissingNode() || content.isNull()) {
            throw new IllegalStateException(id + " returned a null completion");
        }
        String value;
        if (content.isTextual()) {
            value = content.textValue();
        } else if (content.isArray()) {
            StringBuilder joined = new StringBuilder();
            content.forEach(part -> {
                JsonNode text = part.isTextual() ? part : part.get("text");
                if (text != null && text.isTextual() && !text.textValue().isBlank()) {
                    if (!joined.isEmpty()) joined.append('\n');
                    joined.append(text.textValue());
                }
            });
            value = joined.toString();
        } else {
            throw new IllegalStateException(id + " returned an unsupported completion format");
        }
        if (value == null || value.isBlank() || "null".equalsIgnoreCase(value.trim())) {
            throw new IllegalStateException(id + " returned an empty completion");
        }
        return value;
    }
    private long elapsed(long start) { return (System.nanoTime() - start) / 1_000_000; }
}
