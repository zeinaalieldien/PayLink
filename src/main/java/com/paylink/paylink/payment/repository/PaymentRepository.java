```java
package com.paylink.paylink.payment.repository;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByPaymentReference(String paymentReference);

    Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    List<Payment> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<Payment> findByBillerId(UUID billerId);

    List<Payment> findByBillerIdAndCreatedAtBetween(
            UUID billerId,
            Instant start,
            Instant end
    );

    List<Payment> findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
            PaymentStatus status,
            Instant now
    );

    List<Payment> findByStatusAndReconciliationRequiredFalseAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
            PaymentStatus status,
            Instant now
    );
}
```