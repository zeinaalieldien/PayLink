package com.paylink.paylink.billers.aquaco.mock;

import java.math.BigDecimal;
import java.util.Map;

/** Plain data holders of the AquaCo mock. Names follow the AquaCo XML element names. */
public final class AquaCoMockDtos {

    private AquaCoMockDtos() {
    }

    /** A parsed SOAP request: the operation name and the text of each field inside it. */
    public record SoapRequest(String operation, Map<String, String> fields) {
        public String field(String name) {
            return fields.get(name);
        }
    }

    /** Result of the GetWaterBill operation. */
    public record BillInquiryResponse(
            String subscriberNo,
            String subscriberName,
            BigDecimal outstandingAmount,
            String currencyCode,
            String billingMonth) {
    }

    /** Result of the PayWaterBill operation. */
    public record PaymentResponse(
            String resultCode,
            String aquaTxnId,
            String paymentRef,
            BigDecimal paidAmount) {
    }
}
