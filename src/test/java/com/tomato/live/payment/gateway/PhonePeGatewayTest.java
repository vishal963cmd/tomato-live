package com.tomato.live.payment.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.phonepe.sdk.pg.common.models.response.CallbackData;
import com.phonepe.sdk.pg.common.models.response.CallbackResponse;
import com.phonepe.sdk.pg.common.models.response.OrderStatusResponse;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.phonepe.sdk.pg.payments.v2.models.request.StandardCheckoutPayRequest;
import com.phonepe.sdk.pg.payments.v2.models.response.StandardCheckoutPayResponse;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

class PhonePeGatewayTest {
    @Test
    void initiateConvertsRupeesToPaiseAndReturnsCheckoutUrl() {
        StandardCheckoutClient client = mock(StandardCheckoutClient.class);
        when(client.pay(any()))
                .thenReturn(
                        StandardCheckoutPayResponse.builder()
                                .redirectUrl("https://sandbox.phonepe.test/checkout/123")
                                .build());
        PhonePePaymentGateway gateway =
                new PhonePePaymentGateway(client, "https://app.example/return");

        UUID orderId = UUID.randomUUID();
        var result = gateway.initiate(orderId, new BigDecimal("149.50"), "INR");

        ArgumentCaptor<StandardCheckoutPayRequest> captor =
                ArgumentCaptor.forClass(StandardCheckoutPayRequest.class);
        verify(client).pay(captor.capture());

        assertEquals("PHONEPE", result.provider());
        assertEquals(orderId.toString(), result.reference());
        assertEquals("https://sandbox.phonepe.test/checkout/123", result.checkoutUrl());
        assertEquals(14950L, captor.getValue().getAmount());
        assertEquals(orderId.toString(), captor.getValue().getMerchantOrderId());
    }

    @Test
    void initiateRejectsUnsupportedCurrencyAndNonPositiveAmount() {
        PhonePePaymentGateway gateway =
                new PhonePePaymentGateway(
                        mock(StandardCheckoutClient.class), "https://app.example/return");
        UUID orderId = UUID.randomUUID();

        assertThrows(
                IllegalArgumentException.class,
                () -> gateway.initiate(orderId, new BigDecimal("10.00"), "USD"));
        assertThrows(
                IllegalArgumentException.class,
                () -> gateway.initiate(orderId, BigDecimal.ZERO, "INR"));
    }

    @Test
    void callbackControllerRejectsBlankCredentialsAndInvalidSignatures() {
        StandardCheckoutClient client = mock(StandardCheckoutClient.class);
        when(client.validateCallback("user", "pass", "Basic bad", "{}"))
                .thenThrow(new RuntimeException("Invalid callback"));
        PhonePeCallbackService service = new PhonePeCallbackService(client, new JdbcTemplate());

        assertThrows(
                IllegalStateException.class,
                () -> new PhonePeCallbackController(client, service, " ", "pass"));
        assertThrows(
                IllegalStateException.class,
                () -> new PhonePeCallbackController(client, service, "user", ""));

        PhonePeCallbackController controller =
                new PhonePeCallbackController(client, service, "user", "pass");
        var response = controller.callback("Basic bad", "{}");
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("INVALID_SIGNATURE", response.getBody().status());
    }

    @Test
    void callbackServiceRejectsAmountMismatchAgainstOrderTotal() {
        UUID orderId = UUID.randomUUID();
        StandardCheckoutClient client = mock(StandardCheckoutClient.class);
        when(client.getOrderStatus(orderId.toString()))
                .thenReturn(
                        OrderStatusResponse.builder()
                                .merchantOrderId(orderId.toString())
                                .orderId("OMO123")
                                .state("COMPLETED")
                                .amount(100L)
                                .build());

        JdbcTemplate jdbc =
                new JdbcTemplate() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <T> T query(
                            String sql, ResultSetExtractor<T> rse, Object... args) {
                        try {
                            var constructor =
                                    PhonePeCallbackService.class.getDeclaredClasses()[0]
                                            .getDeclaredConstructors()[0];
                            constructor.setAccessible(true);
                            return (T)
                                    constructor.newInstance(
                                            "PENDING_PAYMENT",
                                            new BigDecimal("149.50"),
                                            null,
                                            null);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }

                    @Override
                    public <T> T queryForObject(
                            String sql, Class<T> requiredType, Object... args) {
                        return requiredType.cast(0);
                    }
                };

        PhonePeCallbackService service = new PhonePeCallbackService(client, jdbc);
        CallbackResponse callback =
                CallbackResponse.builder()
                        .event("checkout.order.completed")
                        .payload(
                                CallbackData.builder()
                                        .merchantOrderId(orderId.toString())
                                        .orderId("OMO123")
                                        .state("COMPLETED")
                                        .build())
                        .build();

        assertThrows(IllegalArgumentException.class, () -> service.process(callback));
    }

    @Test
    void callbackServiceReturnsDuplicateWhenEventAlreadyRecorded() {
        UUID orderId = UUID.randomUUID();
        StandardCheckoutClient client = mock(StandardCheckoutClient.class);
        when(client.getOrderStatus(orderId.toString()))
                .thenReturn(
                        OrderStatusResponse.builder()
                                .merchantOrderId(orderId.toString())
                                .orderId("OMO123")
                                .state("COMPLETED")
                                .amount(14950L)
                                .build());

        AtomicInteger updates = new AtomicInteger();
        JdbcTemplate jdbc =
                new JdbcTemplate() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <T> T query(
                            String sql, ResultSetExtractor<T> rse, Object... args) {
                        try {
                            var constructor =
                                    PhonePeCallbackService.class.getDeclaredClasses()[0]
                                            .getDeclaredConstructors()[0];
                            constructor.setAccessible(true);
                            return (T)
                                    constructor.newInstance(
                                            "PLACED",
                                            new BigDecimal("149.50"),
                                            UUID.randomUUID(),
                                            "SUCCEEDED");
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }

                    @Override
                    public <T> T queryForObject(
                            String sql, Class<T> requiredType, Object... args) {
                        return requiredType.cast(1);
                    }

                    @Override
                    public int update(String sql, Object... args) {
                        updates.incrementAndGet();
                        return 1;
                    }
                };

        PhonePeCallbackService service = new PhonePeCallbackService(client, jdbc);
        CallbackResponse callback =
                CallbackResponse.builder()
                        .event("checkout.order.completed")
                        .payload(
                                CallbackData.builder()
                                        .merchantOrderId(orderId.toString())
                                        .orderId("OMO123")
                                        .state("COMPLETED")
                                        .build())
                        .build();

        assertEquals("DUPLICATE", service.process(callback));
        assertEquals(0, updates.get());
    }
}
