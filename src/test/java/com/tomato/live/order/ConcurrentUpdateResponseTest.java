package com.tomato.live.order;

import com.tomato.live.common.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import static org.junit.jupiter.api.Assertions.*;

class ConcurrentUpdateResponseTest {
    @Test void concurrentChangesReturnConflict() {
        var response = new ApiExceptionHandler().concurrentUpdate(new OptimisticLockingFailureException("fixture"));
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("CONCURRENT_UPDATE", response.getBody().errorCode());
    }
}
