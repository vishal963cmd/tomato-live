package com.tomato.live.common;

import java.time.Instant;
import java.util.List;

public record ApiError(
        boolean success,
        Instant timestamp,
        int status,
        String errorCode,
        String message,
        String path,
        String traceId,
        List<Detail> details) {
    public record Detail(String field, String message) {}
}
