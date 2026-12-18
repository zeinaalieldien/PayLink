package com.paylink.paylink.billers.adapter;

/** Common port used by payment processing; protocol details stay inside each adapter. */
public interface BillerAdapter {
    String billerCode();
    BillerBillInquiry inquire(String customerIdentifier);
    BillerPaymentResult submitPayment(BillerPaymentRequest request);
    BillerPaymentResult queryStatus(String reference);
}
