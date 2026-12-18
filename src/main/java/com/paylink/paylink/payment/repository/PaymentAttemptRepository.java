
package com.paylink.paylink.payment.repository;

import com.paylink.paylink.payment.entity.PaymentAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, UUID> {

    boolean existsByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    @Query("""
            SELECT COUNT(a)
            FROM PaymentAttempt a
            WHERE a.customerId = :customerId
              AND a.attemptedAt > :cutoff
            """)
    long countRecentAttempts(
            @Param("customerId") UUID customerId,
            @Param("cutoff") Instant cutoff
    );
}
