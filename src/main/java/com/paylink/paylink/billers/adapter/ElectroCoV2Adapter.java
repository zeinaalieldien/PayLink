package com.paylink.paylink.billers.adapter;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Client;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.BillInquiry;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentOrder;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentResult;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Exception;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** ElectroCo v2 adapter. Delegates signing, renamed fields and piaster conversion to the existing v2 client. */
@Component
public class ElectroCoV2Adapter implements BillerAdapter {
    private final ElectroCoV2Client client;
    public ElectroCoV2Adapter(ElectroCoV2Client client) { this.client = client; }
    @Override public String billerCode() { return "ELECTROCO_V2"; }
    @Override public BillerBillInquiry inquire(String id) {
        BillInquiry b = execute(() -> client.inquireBill(id));
        return new BillerBillInquiry(b.meterNumber(), b.customerName(), b.amountDue(), b.currency(), b.billingPeriod(), b.dueDate());
    }
    @Override public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
        return map(execute(() -> client.pay(new PaymentOrder(r.customerIdentifier(), r.amount(), r.reference()))));
    }
    @Override public BillerPaymentResult queryStatus(String ref) { return map(execute(() -> client.getPayment(ref))); }
    /** Converts ElectroCo v2 errors to the one exception type Payment Processing handles. */
    private <T> T execute(Supplier<T> call) {
        try { return call.get(); }
        catch (ElectroCoV2Exception e) {
            throw new BillerIntegrationException(billerCode(), e.getErrorCode(), e.getMessage(), "BILLER_TIMEOUT".equals(e.getErrorCode()), e);
        }
    }
    private static BillerPaymentResult map(PaymentResult p) { return new BillerPaymentResult(p.status(), p.transactionId(), p.reference(), p.meterNumber(), p.amount(), p.currency(), p.paidAt()); }
}
