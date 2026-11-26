package com.aiguard.ai.gateway.provider.cloudflare;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudflareWorkersAiProviderTest {
    @Test void disablesThinkingForUserFacingCompletions() {
        var provider = new CloudflareWorkersAiProvider("token", "account", "@cf/google/gemma-4-26b-a4b-it", 2);
        var payload = new ObjectMapper().createObjectNode();
        provider.customizePayload(payload);
        assertFalse(payload.at("/chat_template_kwargs/enable_thinking").asBoolean(true));
    }
}
