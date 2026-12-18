
package com.paylink.paylink.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
    name = "payment_attempts",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_payment_attempt_customer_key",
            columnNames = {"customer_id", "idempotency_key"}
        )
    }
)
public class PaymentAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "attempt_id", nullable = false, updatable = false, length = 36)
    private UUID attemptId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "customer_id", nullable = false, length = 36)
    private UUID customerId;

    @Column(name = "idempotency_key", nullable = false, length = 120)
    private String idempotencyKey;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    protected PaymentAttempt() {
    }

   public PaymentAttempt(UUID customerId, String idempotencyKey, Instant attemptedAt) {
    this.customerId = customerId;
    this.idempotencyKey = idempotencyKey;
    this.attemptedAt = attemptedAt;
}

    @PrePersist
    void prePersist() {
        if (attemptedAt == null) {
            attemptedAt = Instant.now();
        }
    }

    public UUID getAttemptId() {
        return attemptId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }
}
