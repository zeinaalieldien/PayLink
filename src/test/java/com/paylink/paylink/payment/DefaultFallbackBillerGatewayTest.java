
package com.paylink.paylink.payment;

import com.paylink.paylink.payment.gateway.BillerPaymentRequest;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.gateway.BillerPaymentResult.BillerOutcome;
import com.paylink.paylink.payment.gateway.DefaultFallbackBillerGateway;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultFallbackBillerGatewayTest {

    private final DefaultFallbackBillerGateway gateway =
            new DefaultFallbackBillerGateway();

    @Test
    void submitPaymentReturnsUnknownWhenIntegrationIsUnavailable() {
        BillerPaymentResult result = gateway.submitPayment(null);

        assertThat(result.outcome())
                .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
        assertThat(result.message())
                .isEqualTo("Biller integration adapter unavailable");
    }

    @Test
    void queryPaymentStatusReturnsUnknownAndPreservesBillerReference() {
        BillerPaymentResult result = gateway.queryPaymentStatus(
                "PAY-123", "BILLER-REF-123"
        );

        assertThat(result.outcome())
                .isEqualTo(BillerOutcome.TIMEOUT_OR_UNKNOWN);
        assertThat(result.billerReference())
                .isEqualTo("BILLER-REF-123");
        assertThat(result.message())
                .isEqualTo("Biller integration adapter unavailable");
    }
}
