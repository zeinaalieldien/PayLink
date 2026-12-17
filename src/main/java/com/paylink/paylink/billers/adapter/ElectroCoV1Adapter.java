package com.paylink.paylink.billers.adapter;

import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** ElectroCo REST/JSON API v1 adapter. */
@Component
public class ElectroCoV1Adapter implements BillerAdapter {
    private final RestClient client;
    public ElectroCoV1Adapter(@Value("${paylink.electroco.v1.base-url:http://localhost:8080/mock/electroco/api/v1}") String baseUrl,
                              @Value("${paylink.electroco.v1.timeout-ms:10000}") long timeoutMs) {
        this.client = AdapterHttp.client(baseUrl, timeoutMs);
    }
    @Override public String billerCode() { return "ELECTROCO_V1"; }
    @Override public BillerBillInquiry inquire(String id) {
        V1Bill b = execute(() -> client.get().uri("/bills/{id}", id).retrieve().body(V1Bill.class));
        return new BillerBillInquiry(b.meterNumber(), b.customerName(), b.amountDue(), b.currency(), b.billingPeriod(), b.dueDate());
    }
    @Override public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
        V1Payment p = execute(() -> client.post().uri("/payments").body(new V1PaymentRequest(r.customerIdentifier(), r.amount(), r.reference())).retrieve().body(V1Payment.class));
        return map(p);
    }
    @Override public BillerPaymentResult queryStatus(String ref) { return map(execute(() -> client.get().uri("/payments/{ref}", ref).retrieve().body(V1Payment.class))); }
    private static BillerPaymentResult map(V1Payment p) { return new BillerPaymentResult(p.status(), p.transactionId(), p.reference(), p.meterNumber(), p.amount(), p.currency(), p.paidAt()); }
    private <T> T execute(java.util.function.Supplier<T> call) { try { return call.get(); } catch (ResourceAccessException e) { throw AdapterHttp.failure(billerCode(), e); } catch (org.springframework.web.client.RestClientResponseException e) { throw AdapterHttp.httpFailure(billerCode(), e); } }
    private record V1Bill(String meterNumber, String customerName, BigDecimal amountDue, String currency, String billingPeriod, String dueDate) { }
    private record V1PaymentRequest(String meterNumber, BigDecimal amount, String reference) { }
    private record V1Payment(String status, String transactionId, String reference, String meterNumber, BigDecimal amount, String currency, String paidAt) { }
}
