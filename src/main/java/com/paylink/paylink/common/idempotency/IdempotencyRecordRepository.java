package com.paylink.paylink.common.idempotency;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM IdempotencyRecord r WHERE r.idempotencyKey = :key")
	Optional<IdempotencyRecord> findByKeyForUpdate(@Param("key") String key);
}
