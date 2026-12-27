package com.tomato.live.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.ServletException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

class RequestTraceFilterTest {
    private final RequestTraceFilter filter = new RequestTraceFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void propagatesValidatedRequestIdsToMdcAndResponse() throws Exception {
        MockHttpServletRequest request = request();
        request.addHeader("X-Trace-Id", "trace-123");
        request.addHeader("X-Correlation-Id", "correlation-456");
        request.addHeader("X-Request-Id", "request-789");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (ignoredRequest, ignoredResponse) -> {
                    assertEquals("trace-123", MDC.get("traceId"));
                    assertEquals("correlation-456", MDC.get("correlationId"));
                    assertEquals("request-789", MDC.get("requestId"));
                });

        assertEquals("trace-123", response.getHeader("X-Trace-Id"));
        assertEquals("correlation-456", response.getHeader("X-Correlation-Id"));
        assertEquals("request-789", response.getHeader("X-Request-Id"));
    }

    @Test
    void replacesInvalidIdsAndRestoresExistingMdcAfterFailure() {
        MDC.put("upstream", "keep-me");
        MockHttpServletRequest request = request();
        request.addHeader("X-Trace-Id", "bad\nvalue");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThrows(
                ServletException.class,
                () ->
                        filter.doFilter(
                                request,
                                response,
                                (ignoredRequest, ignoredResponse) -> {
                                    throw new ServletException("test failure");
                                }));

        String generatedTraceId = response.getHeader("X-Trace-Id");
        assertNotNull(generatedTraceId);
        assertTrue(generatedTraceId.matches("[0-9a-f-]{36}"));
        assertEquals("keep-me", MDC.get("upstream"));
        assertEquals(null, MDC.get("traceId"));
    }

    @Test
    void generatedRequestIdIsReturnedForRequestsWithoutHeaders()
            throws IOException, ServletException {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(), response, (ignoredRequest, ignoredResponse) -> {});

        assertNotNull(response.getHeader("X-Trace-Id"));
        assertNotNull(response.getHeader("X-Correlation-Id"));
        assertNotNull(response.getHeader("X-Request-Id"));
    }

    private MockHttpServletRequest request() {
        return new MockHttpServletRequest("GET", "/api/orders");
    }
}
