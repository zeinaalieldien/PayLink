
package com.paylink.paylink.payment;

import com.paylink.paylink.billers.adapter.BillerAdapter;
import com.paylink.paylink.billers.adapter.BillerAdapterFactory;
import com.paylink.paylink.billers.adapter.BillerIntegrationException;
import com.paylink.paylink.billers.adapter.ElectroCoV1Adapter;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentRequest;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentResponse;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockException;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockService;
import com.paylink.paylink.payment.gateway.AdapterBackedBillerGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentRequest;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.gateway.BillerPaymentResult.BillerOutcome;
import com.paylink.paylink.payment.gateway.RetryCapability;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdapterBackedBillerGatewayTest {

    @Test
    void selectsAdapterViaFactoryAndHandlesSuccessBeforeTimeout() {
        BillerAdapter electroV2 = mock(BillerAdapter.class);
        when(electroV2.billerCode()).thenReturn("ELECTROCO_V2");
        when(electroV2.submitPayment(any())).thenReturn(
                new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "PAID", "ELC-100", "PAY-OK-1", "10000001",
                        new BigDecimal("100.00"), "EGP", "2026-12-17T10:00:00Z"
                )
        );

        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(electroV2));
        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                factory, "ELECTROCO_V2",
                "http://localhost:8080/api/billers/topupnet/callback"
        );

        BillerPaymentResult result = gateway.submitPayment(
                sampleRequest("ELECTROCO", "PAY-OK-1", "10000001")
        );

        assertThat(result.outcome()).isEqualTo(BillerOutcome.SUCCEEDED);
        assertThat(result.billerReference()).isEqualTo("ELC-100");
        verify(electroV2, times(1)).submitPayment(any());
    }

    @Test
    void mapsTimeoutAnd5xxToUnknownWhileRefusalMapsToFailed() {
        BillerAdapter electroV2 = mock(BillerAdapter.class);
        when(electroV2.billerCode()).thenReturn("ELECTROCO_V2");

        when(electroV2.submitPayment(any()))
                .thenThrow(new BillerIntegrationException(
                        "ELECTROCO_V2", "BILLER_TIMEOUT",
                        "Read timed out", true, null))
                .thenThrow(new BillerIntegrationException(
                        "ELECTROCO_V2", "BILLER_HTTP_500",
                        "Server error", false, null))
                .thenThrow(new BillerIntegrationException(
                        "ELECTROCO_V2", "PAYMENT_REFUSED",
                        "Refused", false, null));

        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(electroV2));
        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                factory, "ELECTROCO_V2",
                "http://localhost:8080/api/billers/topupnet/callback"
        );

        assertThat(gateway.submitPayment(
                sampleRequest("ELECTROCO", "PAY-TO", "99999902")).outcome())
                .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

        assertThat(gateway.submitPayment(
                sampleRequest("ELECTROCO", "PAY-500", "99999901")).outcome())
                .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

        assertThat(gateway.submitPayment(
                sampleRequest("ELECTROCO", "PAY-422", "99999903")).outcome())
                .isEqualTo(BillerOutcome.FAILED);
    }

    @Test
    void topUpNetAcceptedIsUnknownUntilCallbackOrStatusQuery() {
        BillerAdapter topUpNet = mock(BillerAdapter.class);
        when(topUpNet.billerCode()).thenReturn("TOPUPNET");
        when(topUpNet.submitPayment(any())).thenReturn(
                new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "ACCEPTED", "TUN-1", "PAY-TOP-1",
                        "01000000000", new BigDecimal("50.00"), "EGP", null
                )
        );
        when(topUpNet.queryStatus("PAY-TOP-1")).thenReturn(
                new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "SUCCESS", "TUN-1", "PAY-TOP-1",
                        "01000000000", new BigDecimal("50.00"),
                        "EGP", "2026-12-17T10:01:00Z"
                )
        );

        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(topUpNet));
        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                factory, "ELECTROCO_V2",
                "http://localhost:8080/api/billers/topupnet/callback"
        );

        BillerPaymentResult initial = gateway.submitPayment(new BillerPaymentRequest(
                UUID.randomUUID(), "PAY-TOP-1", UUID.randomUUID(),
                "TOPUPNET", UUID.randomUUID(), "MOBILE_TOPUP",
                ServiceCategory.MOBILE, new BigDecimal("50.00"),
                Map.of("mobileNumber", "01000000000")
        ));

        assertThat(initial.outcome()).isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
        assertThat(gateway.getRetryCapability("TOPUPNET"))
                .isEqualTo(RetryCapability.STATUS_INQUIRY);

        BillerPaymentResult queried = gateway.queryPaymentStatus(
                "TOPUPNET", "PAY-TOP-1", "TUN-1"
        );

        assertThat(queried.outcome()).isEqualTo(BillerOutcome.SUCCEEDED);
        verify(topUpNet, times(1)).submitPayment(any());
        verify(topUpNet, times(1)).queryStatus("PAY-TOP-1");
    }

    @Test
    void aquaCoReportsUnsupportedStatusInquiryAndNeverResubmitsOnQuery() {
        BillerAdapter aquaCo = mock(BillerAdapter.class);
        when(aquaCo.billerCode()).thenReturn("AQUACO");

        BillerAdapterFactory factory = new BillerAdapterFactory(List.of(aquaCo));
        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                factory, "ELECTROCO_V2",
                "http://localhost:8080/api/billers/topupnet/callback"
        );

        assertThat(gateway.getRetryCapability("AQUACO"))
                .isEqualTo(RetryCapability.UNSUPPORTED);

        BillerPaymentResult result = gateway.queryPaymentStatus(
                "AQUACO", "PAY-AQ-1", null
        );

        assertThat(result.outcome()).isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
        verify(aquaCo, never()).submitPayment(any());
        verify(aquaCo, never()).queryStatus(any());
    }

    @Test
    void electroCo12SecondSlowResponseTimesOutAt10SecondsThenSucceedsOnStatusInquiry()
            throws Exception {

        ObjectMapper mapper = new ObjectMapper();
        ElectroCoMockService mockService = new ElectroCoMockService(12_000L);

        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/mock/electroco/api/v1/payments", exchange -> {
            String path = exchange.getRequestURI().getPath();
            try {
                if ("POST".equals(exchange.getRequestMethod())) {
                    PaymentRequest req = mapper.readValue(
                            exchange.getRequestBody(), PaymentRequest.class
                    );
                    PaymentResponse resp = mockService.pay(req);
                    writeJson(exchange, 200, mapper.writeValueAsBytes(resp));
                } else if ("GET".equals(exchange.getRequestMethod())) {
                    String ref = path.substring(path.lastIndexOf('/') + 1);
                    PaymentResponse resp = mockService.getPayment(ref);
                    writeJson(exchange, 200, mapper.writeValueAsBytes(resp));
                } else {
                    exchange.sendResponseHeaders(405, -1);
                    exchange.close();
                }
            } catch (ElectroCoMockException ex) {
                byte[] err = ("{\"code\":\"" + ex.getErrorCode() + "\"}")
                        .getBytes(StandardCharsets.UTF_8);
                writeJson(exchange, ex.getStatus().value(), err);
            }
        });
        server.start();

        try {
            String baseUrl = "http://localhost:" + server.getAddress().getPort()
                    + "/mock/electroco/api/v1";

            ElectroCoV1Adapter v1Adapter = new ElectroCoV1Adapter(baseUrl, 10_000L);
            AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                    new BillerAdapterFactory(List.of(v1Adapter)),
                    "ELECTROCO_V1",
                    "http://localhost:8080/api/billers/topupnet/callback"
            );

            long startMs = System.currentTimeMillis();

            BillerPaymentResult initialResult = gateway.submitPayment(
                    sampleRequest(
                            "ELECTROCO", "PAY-SLOW-12S",
                            ElectroCoMockService.SLOW_RESPONSE_METER
                    )
            );

            long elapsedMs = System.currentTimeMillis() - startMs;

            assertThat(initialResult.outcome())
                    .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
            assertThat(elapsedMs).isGreaterThanOrEqualTo(9_500L).isLessThan(11_900L);

            Thread.sleep(2_600L);

            BillerPaymentResult inquiryResult = gateway.queryPaymentStatus(
                    "ELECTROCO", "PAY-SLOW-12S", null
            );

            assertThat(inquiryResult.outcome()).isEqualTo(BillerOutcome.SUCCEEDED);
            assertThat(inquiryResult.billerReference()).startsWith("ELC-");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsNullRequestAndMissingBillerCode() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of());
        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                factory, "ELECTROCO_V2", "http://localhost/callback"
        );

        assertThat(gateway.submitPayment(null).outcome())
                .isEqualTo(BillerOutcome.FAILED);

        BillerPaymentRequest missingCode = new BillerPaymentRequest(
                UUID.randomUUID(), "PAY-1", UUID.randomUUID(),
                " ", UUID.randomUUID(), "TEST",
                ServiceCategory.ELECTRICITY,
                new BigDecimal("100.00"), Map.of()
        );

        assertThat(gateway.submitPayment(missingCode).outcome())
                .isEqualTo(BillerOutcome.FAILED);
    }

    @Test
    void returnsUnknownWhenAdapterIsNotRegistered() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of());
        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                factory, "ELECTROCO_V2", "http://localhost/callback"
        );

        BillerPaymentResult result = gateway.submitPayment(
                sampleRequest("UNKNOWN_BILLER", "PAY-UNKNOWN", "12345")
        );

        assertThat(result.outcome()).isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
    }

    @Test
    void returnsUnknownWhenAdapterThrowsUnexpectedRuntimeException() {
        BillerAdapter adapter = mock(BillerAdapter.class);
        when(adapter.billerCode()).thenReturn("AQUACO");
        when(adapter.submitPayment(any()))
                .thenThrow(new IllegalStateException("Unexpected error"));

        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                new BillerAdapterFactory(List.of(adapter)),
                "ELECTROCO_V2", "http://localhost/callback"
        );

        BillerPaymentResult result = gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-ERROR", "12345")
        );

        assertThat(result.outcome()).isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
    }

    @Test
    void mapsNullAdapterResponseToUnknown() {
        BillerAdapter adapter = mock(BillerAdapter.class);
        when(adapter.billerCode()).thenReturn("AQUACO");
        when(adapter.submitPayment(any())).thenReturn(null);

        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                new BillerAdapterFactory(List.of(adapter)),
                "ELECTROCO_V2", "http://localhost/callback"
        );

        BillerPaymentResult result = gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-NULL", "12345")
        );

        assertThat(result.outcome()).isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
    }

    @Test
    void mapsNullAdapterStatusToUnknown() {
        BillerAdapter adapter = mock(BillerAdapter.class);
        when(adapter.billerCode()).thenReturn("AQUACO");
        when(adapter.submitPayment(any())).thenReturn(
                new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        null, null, "PAY-NULL-STATUS", "12345",
                        new BigDecimal("100.00"), "EGP", null
                )
        );

        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                new BillerAdapterFactory(List.of(adapter)),
                "ELECTROCO_V2", "http://localhost/callback"
        );

        BillerPaymentResult result = gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-NULL-STATUS", "12345")
        );

        assertThat(result.outcome()).isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
    }

    @Test
    void mapsDifferentAdapterStatusesCorrectly() {
        BillerAdapter adapter = mock(BillerAdapter.class);
        when(adapter.billerCode()).thenReturn("AQUACO");

        when(adapter.submitPayment(any()))
                .thenReturn(new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "SUCCESS", "TX-1", "PAY-1", "12345",
                        new BigDecimal("100.00"), "EGP", null
                ))
                .thenReturn(new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "FAILED", "TX-2", "PAY-2", "12345",
                        new BigDecimal("100.00"), "EGP", null
                ))
                .thenReturn(new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "PENDING", "TX-3", "PAY-3", "12345",
                        new BigDecimal("100.00"), "EGP", null
                ))
                .thenReturn(new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                        "SOMETHING_ELSE", "TX-4", "PAY-4", "12345",
                        new BigDecimal("100.00"), "EGP", null
                ));

        AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
                new BillerAdapterFactory(List.of(adapter)),
                "ELECTROCO_V2", "http://localhost/callback"
        );

        assertThat(gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-1", "12345")).outcome())
                .isEqualTo(BillerOutcome.SUCCEEDED);

        assertThat(gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-2", "12345")).outcome())
                .isEqualTo(BillerOutcome.FAILED);

        assertThat(gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-3", "12345")).outcome())
                .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

        assertThat(gateway.submitPayment(
                sampleRequest("AQUACO", "PAY-4", "12345")).outcome())
                .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
    }

    private static void writeJson(
            com.sun.net.httpserver.HttpExchange exchange,
            int status,
            byte[] body
    ) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static BillerPaymentRequest sampleRequest(
            String billerCode,
            String paymentRef,
            String meterNumber
    ) {
        return new BillerPaymentRequest(
                UUID.randomUUID(),
                paymentRef,
                UUID.randomUUID(),
                billerCode,
                UUID.randomUUID(),
                "ELECTRICITY_BILL",
                ServiceCategory.ELECTRICITY,
                new BigDecimal("100.00"),
                Map.of("meterNumber", meterNumber)
        );
    }

@Test
void queryWithNullOrBlankBillerCodeReturnsUnknown() {
    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of()),
            "ELECTROCO_V2", "http://localhost/callback"
    );

    BillerPaymentResult nullCodeResult =
            gateway.queryPaymentStatus(null, "PAY-1", "BILLER-REF");

    BillerPaymentResult blankCodeResult =
            gateway.queryPaymentStatus(" ", "PAY-2", "BILLER-REF");

    assertThat(nullCodeResult.outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
    assertThat(blankCodeResult.outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
}

@Test
void queryReturnsUnknownForNullResponseAndNullStatus() {
    BillerAdapter adapter = mock(BillerAdapter.class);
    when(adapter.billerCode()).thenReturn("ELECTROCO_V2");
    when(adapter.queryStatus("PAY-1")).thenReturn(null);

    when(adapter.queryStatus("PAY-2")).thenReturn(
            new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                    null, null, "PAY-2", "12345",
                    new BigDecimal("100.00"), "EGP", null
            )
    );

    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of(adapter)),
            "ELECTROCO_V2", "http://localhost/callback"
    );

    assertThat(gateway.queryPaymentStatus(
            "ELECTROCO", "PAY-1", "EXISTING-REF").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

    assertThat(gateway.queryPaymentStatus(
            "ELECTROCO", "PAY-2", "EXISTING-REF").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
}

@Test
void mapsDifferentStatusQueryResultsCorrectly() {
    BillerAdapter adapter = mock(BillerAdapter.class);
    when(adapter.billerCode()).thenReturn("ELECTROCO_V2");

    when(adapter.queryStatus("PAY-1")).thenReturn(
            new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                    "SUCCESS", "TX-1", "PAY-1", "12345",
                    new BigDecimal("100.00"), "EGP", null
            )
    );

    when(adapter.queryStatus("PAY-2")).thenReturn(
            new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                    "FAILED", "TX-2", "PAY-2", "12345",
                    new BigDecimal("100.00"), "EGP", null
            )
    );

    when(adapter.queryStatus("PAY-3")).thenReturn(
            new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                    "PENDING", "TX-3", "PAY-3", "12345",
                    new BigDecimal("100.00"), "EGP", null
            )
    );

    when(adapter.queryStatus("PAY-4")).thenReturn(
            new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                    "OTHER", "TX-4", "PAY-4", "12345",
                    new BigDecimal("100.00"), "EGP", null
            )
    );

    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of(adapter)),
            "ELECTROCO_V2", "http://localhost/callback"
    );

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-1", null).outcome())
            .isEqualTo(BillerOutcome.SUCCEEDED);

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-2", null).outcome())
            .isEqualTo(BillerOutcome.FAILED);

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-3", null).outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-4", null).outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
}

@Test
void queryKeepsExistingBillerReferenceWhenAdapterReturnsNoTransactionId() {
    BillerAdapter adapter = mock(BillerAdapter.class);
    when(adapter.billerCode()).thenReturn("ELECTROCO_V2");

    when(adapter.queryStatus("PAY-1")).thenReturn(
            new com.paylink.paylink.billers.adapter.BillerPaymentResult(
                    "SUCCESS", null, "PAY-1", "12345",
                    new BigDecimal("100.00"), "EGP", null
            )
    );

    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of(adapter)),
            "ELECTROCO_V2", "http://localhost/callback"
    );

    BillerPaymentResult result = gateway.queryPaymentStatus(
            "ELECTROCO", "PAY-1", "EXISTING-REF"
    );

    assertThat(result.outcome()).isEqualTo(BillerOutcome.SUCCEEDED);
    assertThat(result.billerReference()).isEqualTo("EXISTING-REF");
}

@Test
void queryHandlesUnsupportedOperationAndUnexpectedRuntimeException() {
    BillerAdapter adapter = mock(BillerAdapter.class);
    when(adapter.billerCode()).thenReturn("ELECTROCO_V2");

    when(adapter.queryStatus("PAY-1"))
            .thenThrow(new UnsupportedOperationException("Not supported"));

    when(adapter.queryStatus("PAY-2"))
            .thenThrow(new IllegalStateException("Unexpected error"));

    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of(adapter)),
            "ELECTROCO_V2", "http://localhost/callback"
    );

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-1", "REF-1").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-2", "REF-2").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
}

@Test
void queryMapsBillerIntegrationExceptionsToUnknown() {
    BillerAdapter adapter = mock(BillerAdapter.class);
    when(adapter.billerCode()).thenReturn("ELECTROCO_V2");

    when(adapter.queryStatus("PAY-1"))
            .thenThrow(new BillerIntegrationException(
                    "ELECTROCO_V2", "PAYMENT_NOT_FOUND",
                    "Payment not found", false, null
            ));

    when(adapter.queryStatus("PAY-2"))
            .thenThrow(new BillerIntegrationException(
                    "ELECTROCO_V2", "BILLER_HTTP_500",
                    "Server error", false, null
            ));

    when(adapter.queryStatus("PAY-3"))
            .thenThrow(new BillerIntegrationException(
                    "ELECTROCO_V2", "BILLER_TIMEOUT",
                    "Read timed out", true, null
            ));

    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of(adapter)),
            "ELECTROCO_V2", "http://localhost/callback"
    );

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-1", "REF-1").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-2", "REF-2").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);

    assertThat(gateway.queryPaymentStatus("ELECTROCO", "PAY-3", "REF-3").outcome())
            .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
}

@Test
void retryCapabilityHandlesBlankCodesAndElectroCoAliases() {
    AdapterBackedBillerGateway gateway = new AdapterBackedBillerGateway(
            new BillerAdapterFactory(List.of()),
            "ELECTROCO_V1", "http://localhost/callback"
    );

    assertThat(gateway.getRetryCapability(null))
            .isEqualTo(RetryCapability.UNSUPPORTED);

    assertThat(gateway.getRetryCapability(" "))
            .isEqualTo(RetryCapability.UNSUPPORTED);

    assertThat(gateway.getRetryCapability(" electroco "))
            .isEqualTo(RetryCapability.STATUS_INQUIRY);

    assertThat(gateway.getRetryCapability("AQUACO"))
            .isEqualTo(RetryCapability.UNSUPPORTED);
}

}
