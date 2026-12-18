package com.paylink.paylink.payment.fraud;

import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Order(3)
@Component
public class DuplicateInFlightPaymentRule implements FraudCheckRule {

    private static final List<PaymentStatus> IN_FLIGHT_STATUSES = List.of(
            PaymentStatus.FUNDS_HELD,
            PaymentStatus.SENT_TO_BILLER,
            PaymentStatus.UNKNOWN
    );

    private final PaymentRepository paymentRepository;

    public DuplicateInFlightPaymentRule(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    @Override
    public String ruleName() {
        return "DUPLICATE_IN_FLIGHT_PAYMENT";
    }

    @Override
    public void evaluate(FraudCheckContext context) {

        boolean inFlightExists =
                paymentRepository.existsByCustomerIdAndBillerIdAndServiceIdAndAmountAndStatusInAndIdempotencyKeyNot(
                        context.customerId(),
                        context.billerId(),
                        context.serviceId(),
                        context.amount(),
                        IN_FLIGHT_STATUSES,
                        context.idempotencyKey()
                );

        if (inFlightExists) {
            throw new FraudCheckException(
                    "An active or pending payment for this service and amount is already in progress"
            );
        }
    }
}