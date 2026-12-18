package com.paylink.paylink.payment.repository;

import com.paylink.paylink.payment.entity.PaymentStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PaymentStatusHistoryRepository extends JpaRepository<PaymentStatusHistory, UUID> {

	List<PaymentStatusHistory> findByPaymentIdOrderByChangedAtAsc(UUID paymentId);
}
