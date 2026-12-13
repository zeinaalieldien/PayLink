package com.paylink.paylink.account.repository;

import com.paylink.paylink.account.entity.VerificationRequest;
import com.paylink.paylink.account.entity.VerificationRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface VerificationRequestRepository extends JpaRepository<VerificationRequest, UUID> {

	boolean existsByUser_UserIdAndStatus(UUID userId, VerificationRequestStatus status);

	List<VerificationRequest> findByStatusOrderByCreatedAtAsc(VerificationRequestStatus status);

	List<VerificationRequest> findByUser_UserIdOrderByCreatedAtDesc(UUID userId);
}
