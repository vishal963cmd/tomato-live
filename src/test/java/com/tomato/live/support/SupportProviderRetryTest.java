package com.tomato.live.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.tomato.live.support.service.OpenAiDelayClassifier;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class SupportProviderRetryTest {
    @Test
    void retriesTransientFailureOnce() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://mock/chat"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo("http://mock/chat"))
                .andRespond(
                        withSuccess(
                                "{\"choices\":[{\"message\":{\"content\":\"RIDER_ASSIGNMENT\"}}]}",
                                MediaType.APPLICATION_JSON));
        assertEquals(
                "RIDER_ASSIGNMENT",
                new OpenAiDelayClassifier("http://mock/chat", "fixture", "model", builder)
                        .classify("READY", "late"));
        server.verify();
    }

    @Test
    void stopsAfterTwoTransientFailures() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://mock/chat"))
                .andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT));
        server.expect(requestTo("http://mock/chat"))
                .andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT));
        assertEquals(
                "UNKNOWN",
                new OpenAiDelayClassifier("http://mock/chat", "fixture", "model", builder)
                        .classify("READY", "late"));
        server.verify();
    }
}
