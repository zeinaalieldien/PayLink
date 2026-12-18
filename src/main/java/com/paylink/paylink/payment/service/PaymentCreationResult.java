package com.paylink.paylink.payment.service;

import com.paylink.paylink.payment.entity.Payment;

public record PaymentCreationResult(Payment payment, boolean created) {
}
