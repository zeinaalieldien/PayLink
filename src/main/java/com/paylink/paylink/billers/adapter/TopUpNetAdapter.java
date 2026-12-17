package com.paylink.paylink.billers.adapter;

import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackService;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** TopUpNet REST adapter. Initial ACCEPTED response is pending; final outcome arrives via existing callback controller. */
@Component
public class TopUpNetAdapter implements BillerAdapter {
    private final RestClient client;
    private final TopUpNetCallbackService callbacks;
    public TopUpNetAdapter(TopUpNetCallbackService callbacks,
                           @Value("${paylink.topupnet.base-url:http://localhost:8080/mock/topupnet/api/v1}") String baseUrl,
                           @Value("${paylink.topupnet.timeout-ms:10000}") long timeoutMs) { this.callbacks=callbacks; client=AdapterHttp.client(baseUrl,timeoutMs); }
    @Override public String billerCode() { return "TOPUPNET"; }
    @Override public BillerBillInquiry inquire(String phone) { throw new UnsupportedOperationException("TopUpNet is a prepaid top-up service and has no bill inquiry operation"); }
    @Override public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
        TopUpResponse p=execute(() -> client.post().uri("/topups").body(new TopUpRequest(r.customerIdentifier(),r.amount(),r.reference(),r.callbackUrl())).retrieve().body(TopUpResponse.class));
        // Without this the callback for this reference is rejected as UNKNOWN_TRANSACTION.
        if ("ACCEPTED".equals(p.status())) callbacks.registerPending(p.reference(), p.transactionId(), p.amount());
        return map(p);
    }
    @Override public BillerPaymentResult queryStatus(String ref) { return map(execute(() -> client.get().uri("/topups/{ref}",ref).retrieve().body(TopUpResponse.class))); }
    private BillerPaymentResult map(TopUpResponse p) { return new BillerPaymentResult(p.status(),p.transactionId(),p.reference(),p.phoneNumber(),p.amount(),p.currency(),p.completedAt()); }
    private <T>T execute(java.util.function.Supplier<T> call){try{return call.get();}catch(ResourceAccessException e){throw AdapterHttp.failure(billerCode(),e);}catch(org.springframework.web.client.RestClientResponseException e){throw AdapterHttp.httpFailure(billerCode(),e);}}
    private record TopUpRequest(String phoneNumber, BigDecimal amount, String reference, String callbackUrl){}
    private record TopUpResponse(String status,String transactionId,String reference,String phoneNumber,BigDecimal amount,String currency,String operator,String acceptedAt,String completedAt){}
}
