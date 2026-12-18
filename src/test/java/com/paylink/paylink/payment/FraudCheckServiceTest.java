
package com.paylink.paylink.payment;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.fraud.DuplicateInFlightPaymentRule;
import com.paylink.paylink.payment.fraud.FraudCheckContext;
import com.paylink.paylink.payment.fraud.FraudCheckException;
import com.paylink.paylink.payment.fraud.FraudCheckService;
import com.paylink.paylink.payment.fraud.HighAmountFraudRule;
import com.paylink.paylink.payment.fraud.VelocityFraudRule;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.service.PaymentAttemptResult;
import com.paylink.paylink.payment.service.PaymentAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FraudCheckServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentAttemptService attemptService;

    @Mock
    private AuditService auditService;

    private FraudCheckService fraudCheckService;

    @BeforeEach
    void setUp() {
        fraudCheckService = new FraudCheckService(
                List.of(
                      new HighAmountFraudRule(
    new BigDecimal("5.00"),
    new BigDecimal("10000.00")
),
                        new VelocityFraudRule(attemptService),
                        new DuplicateInFlightPaymentRule(paymentRepository)
                ),
                auditService
        );
    }

    @Test
    void passesValidPaymentBelowThresholds() {
        FraudCheckContext ctx = context("500.00", "502.50");

        when(attemptService.registerAttempt(ctx.customerId(), null))
                .thenReturn(PaymentAttemptResult.RECORDED);
        assertThatCode(() -> fraudCheckService.checkPayment(ctx))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsHighAmountVelocityAndDuplicateInFlightPayments() {
        FraudCheckContext highAmount = context("12000.00", "12002.50");

        assertThatThrownBy(() -> fraudCheckService.checkPayment(highAmount))
                .isInstanceOf(FraudCheckException.class)
                .hasMessageContaining("cannot exceed 10000.00 EGP");

        verify(auditService).record(
                eq(highAmount.customerId()),
                eq("PAYMENT_FRAUD_REJECTED"), any(), any(), any()
        );

        FraudCheckContext velocityCtx = context("100.00", "102.50");

        when(attemptService.registerAttempt(velocityCtx.customerId(), null))
                .thenReturn(PaymentAttemptResult.BLOCKED);

        assertThatThrownBy(() -> fraudCheckService.checkPayment(velocityCtx))
                .isInstanceOf(FraudCheckException.class)
                .hasMessageContaining("Too many payment attempts");

        when(attemptService.registerAttempt(velocityCtx.customerId(), null))
                .thenReturn(PaymentAttemptResult.RECORDED);

        when(paymentRepository.existsByCustomerIdAndBillerIdAndServiceIdAndAmountAndStatusInAndIdempotencyKeyNot(
        eq(velocityCtx.customerId()),
        eq(velocityCtx.billerId()),
        eq(velocityCtx.serviceId()),
        eq(velocityCtx.amount()),
        eq(List.of(
                PaymentStatus.FUNDS_HELD,
                PaymentStatus.SENT_TO_BILLER,
                PaymentStatus.UNKNOWN
        )),
        org.mockito.ArgumentMatchers.isNull()
)).thenReturn(true);

        assertThatThrownBy(() -> fraudCheckService.checkPayment(velocityCtx))
                .isInstanceOf(FraudCheckException.class)
                .hasMessageContaining("already in progress");
    }

    private FraudCheckContext context(String amount, String total) {
        return new FraudCheckContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal(amount),
                new BigDecimal(total),
                Map.of("meterNumber", "12345678")
        );
    }

@Test
void rejectsPaymentBelowMinimumAmount() {
    FraudCheckContext ctx = context("4.99", "4.99");

    assertThatThrownBy(() -> fraudCheckService.checkPayment(ctx))
            .isInstanceOf(FraudCheckException.class)
            .hasMessageContaining("at least 5.00 EGP");
}

@Test
void rejectsPaymentAboveMaximumAmount() {
    FraudCheckContext ctx = context("10000.01", "10000.01");

    assertThatThrownBy(() -> fraudCheckService.checkPayment(ctx))
            .isInstanceOf(FraudCheckException.class)
            .hasMessageContaining("cannot exceed 10000.00 EGP");
}

}
