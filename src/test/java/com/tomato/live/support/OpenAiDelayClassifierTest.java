package com.tomato.live.support;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.tomato.live.support.service.OpenAiDelayClassifier;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OpenAiDelayClassifierTest {
    @Test
    void rejectsLabelInconsistentWithStoredStatus() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://mock/chat"))
                .andRespond(
                        withSuccess(
                                "{\"choices\":[{\"message\":{\"content\":\"RIDER_TRAVEL\"}}]}",
                                org.springframework.http.MediaType.APPLICATION_JSON));
        assertEquals(
                "UNKNOWN",
                new OpenAiDelayClassifier("http://mock/chat", "test", "model", builder)
                        .classify("READY", "late"));
        server.verify();
    }

    @Test
    void acceptsOnlyAllowlistedModelLabel() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://mock/chat"))
                .andExpect(header("Authorization", "Bearer secret"))
                .andRespond(
                        withSuccess(
                                "{\"choices\":[{\"message\":{\"content\":\"RIDER_ASSIGNMENT\"}}]}",
                                org.springframework.http.MediaType.APPLICATION_JSON));
        assertEquals(
                "RIDER_ASSIGNMENT",
                new OpenAiDelayClassifier("http://mock/chat", "secret", "model", builder)
                        .classify("READY", "late"));
        server.verify();
    }

    @Test
    void rejectsHallucinatedModelOutputAndProviderFailure() {
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer s = MockRestServiceServer.bindTo(b).build();
        s.expect(requestTo("http://mock"))
                .andRespond(
                        withSuccess(
                                "{\"choices\":[{\"message\":{\"content\":\"Your order is"
                                    + " DELIVERED\"}}]}",
                                org.springframework.http.MediaType.APPLICATION_JSON));
        assertEquals(
                "UNKNOWN",
                new OpenAiDelayClassifier("http://mock", "secret", "model", b)
                        .classify("READY", "status?"));
        s.verify();
        RestClient.Builder broken = RestClient.builder();
        MockRestServiceServer bad = MockRestServiceServer.bindTo(broken).build();
        bad.expect(requestTo("http://err")).andRespond(withServerError());
        assertEquals(
                "UNKNOWN",
                new OpenAiDelayClassifier("http://err", "secret", "model", broken)
                        .classify("READY", "why"));
        bad.verify();
    }
}
