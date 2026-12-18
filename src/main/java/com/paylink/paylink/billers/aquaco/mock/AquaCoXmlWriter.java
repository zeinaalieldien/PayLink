package com.paylink.paylink.billers.aquaco.mock;

import static com.paylink.paylink.billers.aquaco.mock.AquaCoXmlParser.AQUA_NS;
import static com.paylink.paylink.billers.aquaco.mock.AquaCoXmlParser.SOAP_NS;

import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.PaymentResponse;
import java.math.BigDecimal;

/** Builds AquaCo SOAP response XML as text. All values are XML-escaped. */
public final class AquaCoXmlWriter {

    private AquaCoXmlWriter() {
    }

    public static String billResponse(BillInquiryResponse bill) {
        return envelope("""
                <aq:GetWaterBillResponse xmlns:aq="%s">
                      <aq:SubscriberNo>%s</aq:SubscriberNo>
                      <aq:SubscriberName>%s</aq:SubscriberName>
                      <aq:OutstandingAmount>%s</aq:OutstandingAmount>
                      <aq:CurrencyCode>%s</aq:CurrencyCode>
                      <aq:BillingMonth>%s</aq:BillingMonth>
                    </aq:GetWaterBillResponse>""".formatted(AQUA_NS,
                escape(bill.subscriberNo()), escape(bill.subscriberName()), money(bill.outstandingAmount()),
                escape(bill.currencyCode()), escape(bill.billingMonth())));
    }

    public static String paymentResponse(PaymentResponse payment) {
        return envelope("""
                <aq:PayWaterBillResponse xmlns:aq="%s">
                      <aq:ResultCode>%s</aq:ResultCode>
                      <aq:AquaTxnId>%s</aq:AquaTxnId>
                      <aq:PaymentRef>%s</aq:PaymentRef>
                      <aq:PaidAmount>%s</aq:PaidAmount>
                    </aq:PayWaterBillResponse>""".formatted(AQUA_NS,
                escape(payment.resultCode()), escape(payment.aquaTxnId()), escape(payment.paymentRef()),
                money(payment.paidAmount())));
    }

    public static String fault(AquaCoErrorCode errorCode, String message) {
        String faultCode = errorCode.isServerFault() ? "soap:Server" : "soap:Client";
        return envelope("""
                <soap:Fault>
                      <faultcode>%s</faultcode>
                      <faultstring>%s</faultstring>
                      <detail>
                        <aq:AquaError xmlns:aq="%s">
                          <aq:ErrorCode>%s</aq:ErrorCode>
                          <aq:ErrorText>%s</aq:ErrorText>
                        </aq:AquaError>
                      </detail>
                    </soap:Fault>""".formatted(faultCode, escape(message), AQUA_NS,
                errorCode.code(), escape(message)));
    }

    private static String envelope(String bodyContent) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\">\n"
                + "  <soap:Body>\n    " + bodyContent + "\n  </soap:Body>\n"
                + "</soap:Envelope>\n";
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2).toPlainString();
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
