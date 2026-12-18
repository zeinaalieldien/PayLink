package com.paylink.paylink.billers.aquaco.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.PaymentResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Plain unit tests: no Spring context, no database, and no real waiting. */
class AquaCoMockServiceTest {

    private final List<Long> sleeps = new ArrayList<>();
    private AquaCoMockService service;

    @BeforeEach
    void setUp() {
        sleeps.clear();
        service = new AquaCoMockService(() -> 3000L, sleeps::add); // fake "AquaCo is slow" delay of 3 s
    }

    private void assertError(Runnable call, AquaCoErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AquaCoMockException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }

    // ---- inquiry ----

    @Test
    void inquiry_validSubscriber_returnsBill() {
        BillInquiryResponse bill = service.inquireBill("5000000001");

        assertThat(bill.subscriberNo()).isEqualTo("5000000001");
        assertThat(bill.subscriberName()).isEqualTo("Hoda Mahmoud");
        assertThat(bill.outstandingAmount()).isEqualByComparingTo("120.00");
        assertThat(bill.currencyCode()).isEqualTo("EGP");
        assertThat(bill.billingMonth()).isEqualTo("2026-11");
    }

    @Test
    void inquiry_unknownSubscriber_isNotFound() {
        assertError(() -> service.inquireBill("5000000099"), AquaCoErrorCode.SUBSCRIBER_NOT_FOUND);
    }

    @Test
    void inquiry_missingOrMalformedSubscriber_isInvalidField() {
        assertError(() -> service.inquireBill(null), AquaCoErrorCode.INVALID_FIELD);
        assertError(() -> service.inquireBill("  "), AquaCoErrorCode.INVALID_FIELD);
        assertError(() -> service.inquireBill("123"), AquaCoErrorCode.INVALID_FIELD);
    }

    // ---- payment ----

    @Test
    void payment_fullAmount_succeeds() {
        PaymentResponse payment = service.payBill("5000000001", "120.00", "PAY-1");

        assertThat(payment.resultCode()).isEqualTo("OK");
        assertThat(payment.aquaTxnId()).startsWith("AQ-");
        assertThat(payment.paymentRef()).isEqualTo("PAY-1");
        assertThat(payment.paidAmount()).isEqualByComparingTo("120.00");
    }

    @Test
    void payment_lessThanBill_succeeds() {
        assertThat(service.payBill("5000000001", "50", "PAY-2").paidAmount()).isEqualByComparingTo("50.00");
    }

    @Test
    void payment_aboveBill_isRejected_evenByOneCent() {
        assertError(() -> service.payBill("5000000001", "120.01", "PAY-3"), AquaCoErrorCode.AMOUNT_EXCEEDS_BILL);
        assertError(() -> service.payBill("5000000001", "5000", "PAY-4"), AquaCoErrorCode.AMOUNT_EXCEEDS_BILL);
    }

    @Test
    void payment_rejectedAboveBill_isNotRecorded_soSameRefCanBeRetriedCorrectly() {
        assertError(() -> service.payBill("5000000001", "999.00", "PAY-5"), AquaCoErrorCode.AMOUNT_EXCEEDS_BILL);

        assertThat(service.payBill("5000000001", "100.00", "PAY-5").paymentRef()).isEqualTo("PAY-5");
    }

    @Test
    void payment_invalidAmount_isRejected() {
        for (String bad : new String[] {"0", "-5.00", "abc", "10.001"}) {
            assertError(() -> service.payBill("5000000001", bad, "PAY-6"), AquaCoErrorCode.INVALID_AMOUNT);
        }
    }

    @Test
    void payment_missingFields_areInvalidField() {
        assertError(() -> service.payBill("5000000001", null, "PAY-7"), AquaCoErrorCode.INVALID_FIELD);
        assertError(() -> service.payBill("5000000001", "10.00", null), AquaCoErrorCode.INVALID_FIELD);
        assertError(() -> service.payBill(null, "10.00", "PAY-7"), AquaCoErrorCode.INVALID_FIELD);
        assertError(() -> service.payBill("5000000001", "10.00", "x".repeat(65)), AquaCoErrorCode.INVALID_FIELD);
    }

    @Test
    void payment_unknownSubscriber_isNotFound() {
        assertError(() -> service.payBill("5000000099", "10.00", "PAY-8"), AquaCoErrorCode.SUBSCRIBER_NOT_FOUND);
    }

    // ---- refusal / error scenarios ----

    @Test
    void payment_refusedSubscriber_isRefused() {
        assertError(() -> service.payBill(AquaCoMockService.REFUSED_SUBSCRIBER, "10.00", "PAY-9"),
                AquaCoErrorCode.PAYMENT_REFUSED);
    }

    @Test
    void payment_internalErrorSubscriber_isServerFault() {
        assertThatThrownBy(() -> service.payBill(AquaCoMockService.INTERNAL_ERROR_SUBSCRIBER, "10.00", "PAY-10"))
                .isInstanceOfSatisfying(AquaCoMockException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(AquaCoErrorCode.INTERNAL_ERROR);
                    assertThat(ex.getErrorCode().isServerFault()).isTrue();
                });
    }

    @Test
    void payment_sameRefSameDetails_returnsSameResult() {
        PaymentResponse first = service.payBill("5000000002", "75.50", "PAY-11");
        PaymentResponse second = service.payBill("5000000002", "75.5", "PAY-11");

        assertThat(second.aquaTxnId()).isEqualTo(first.aquaTxnId());
    }

    @Test
    void payment_sameRefDifferentAmount_isReferenceReused() {
        service.payBill("5000000002", "75.50", "PAY-12");

        assertError(() -> service.payBill("5000000002", "10.00", "PAY-12"), AquaCoErrorCode.REFERENCE_REUSED);
    }

    // ---- delay ----

    @Test
    void everyProcessedRequest_waitsTheSimulatedDelayOnce() {
        service.inquireBill("5000000001");
        assertThat(sleeps).containsExactly(3000L);

        service.payBill("5000000001", "10.00", "PAY-13");
        assertThat(sleeps).containsExactly(3000L, 3000L);
    }

    @Test
    void malformedRequests_areRejectedBeforeTheDelay() {
        assertError(() -> service.inquireBill("123"), AquaCoErrorCode.INVALID_FIELD);
        assertError(() -> service.payBill("5000000001", "-1", "PAY-14"), AquaCoErrorCode.INVALID_AMOUNT);

        assertThat(sleeps).isEmpty();
    }

    @Test
    void randomDelay_staysBetweenTwoAndFourSeconds() {
        LongSupplier delay = AquaCoMockService.randomDelay(2000, 4000);

        for (int i = 0; i < 1000; i++) {
            assertThat(delay.getAsLong()).isBetween(2000L, 4000L);
        }
    }

    @Test
    void randomDelay_withInvalidRange_isRejected() {
        assertThatThrownBy(() -> AquaCoMockService.randomDelay(4000, 2000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AquaCoMockService.randomDelay(-1, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
