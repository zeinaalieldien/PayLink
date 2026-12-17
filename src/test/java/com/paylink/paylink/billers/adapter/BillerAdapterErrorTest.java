package com.paylink.paylink.billers.adapter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Client;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Exception;
import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackService;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class BillerAdapterErrorTest {
    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    /** Starts a tiny local server that always gives the same reply. */
    private String serve(int status, String contentType, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://localhost:" + server.getAddress().getPort();
    }

    @Test
    void acceptedTopUpIsRegisteredForItsCallback() throws IOException {
        String url = serve(202, "application/json",
                "{\"status\":\"ACCEPTED\",\"transactionId\":\"TUN-1\",\"reference\":\"REF-1\",\"amount\":50.00}");
        TopUpNetCallbackService callbacks = mock(TopUpNetCallbackService.class);

        new TopUpNetAdapter(callbacks, url, 2000).submitPayment(
                new BillerPaymentRequest("01000000000", new BigDecimal("50.00"), "REF-1", "http://localhost/cb"));

        verify(callbacks).registerPending("REF-1", "TUN-1", new BigDecimal("50.00"));
    }

    @Test
    void aquaCoRefusalKeepsItsErrorCode() throws IOException {
        String url = serve(500, "text/xml",
                "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body><soap:Fault>"
                + "<faultstring>Payment refused</faultstring><detail><aq:AquaError xmlns:aq=\"http://aquaco.example/water/v1\">"
                + "<aq:ErrorCode>AQ-3003</aq:ErrorCode></aq:AquaError></detail></soap:Fault></soap:Body></soap:Envelope>");

        BillerIntegrationException e = assertThrows(BillerIntegrationException.class,
                () -> new AquaCoAdapter(url, 2000).submitPayment(
                        new BillerPaymentRequest("5999999901", new BigDecimal("10.00"), "REF-2", null)));

        assertEquals("AQ-3003", e.getErrorCode());
        assertFalse(e.isTimeout());
    }

    @Test
    void electroCoTimeoutBecomesAnIntegrationTimeout() {
        ElectroCoV2Client client = mock(ElectroCoV2Client.class);
        when(client.pay(any())).thenThrow(
                new ElectroCoV2Exception(HttpStatus.GATEWAY_TIMEOUT, "BILLER_TIMEOUT", "No answer"));

        BillerIntegrationException e = assertThrows(BillerIntegrationException.class,
                () -> new ElectroCoV2Adapter(client).submitPayment(
                        new BillerPaymentRequest("12345678", new BigDecimal("10.00"), "REF-3", null)));

        assertTrue(e.isTimeout());
    }
}
