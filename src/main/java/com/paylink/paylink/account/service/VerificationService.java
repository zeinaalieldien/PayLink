package com.paylink.paylink.account.service;

import com.paylink.paylink.account.dto.AccountDtos.VerificationRequestResponse;
import com.paylink.paylink.account.dto.AccountDtos.VerificationUpgradeRequest;
import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.entity.VerificationRequest;
import com.paylink.paylink.account.entity.VerificationRequestStatus;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.account.repository.VerificationRequestRepository;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.AccountBlockedException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Handles customer BASIC -> VERIFIED upgrade requests and Admin approval/rejection (FR-2).
 */
@Service
public class VerificationService {

	private final UserRepository userRepository;
	private final VerificationRequestRepository verificationRequestRepository;
	private final AuditService auditService;

	public VerificationService(
			UserRepository userRepository,
			VerificationRequestRepository verificationRequestRepository,
			AuditService auditService
	) {
		this.userRepository = userRepository;
		this.verificationRequestRepository = verificationRequestRepository;
		this.auditService = auditService;
	}

	@Transactional
	public VerificationRequestResponse submitUpgradeRequest(UUID customerUserId, VerificationUpgradeRequest dto) {
		User user = userRepository.findById(customerUserId)
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + customerUserId));

		if (user.getStatus() == AccountStatus.BLOCKED) {
			throw new AccountBlockedException("Blocked accounts cannot request verification");
		}
		if (user.getVerificationLevel() == VerificationLevel.VERIFIED) {
			throw new InvalidOperationException("Account is already VERIFIED");
		}
		if (verificationRequestRepository.existsByUser_UserIdAndStatus(
				customerUserId, VerificationRequestStatus.PENDING)) {
			throw new InvalidOperationException("A pending verification request already exists");
		}

		VerificationRequest request = new VerificationRequest();
		request.setUser(user);
		request.setStatus(VerificationRequestStatus.PENDING);
		request.setNotes(dto != null ? dto.notes() : null);

		VerificationRequest saved = verificationRequestRepository.save(request);
		auditService.record(customerUserId, "VERIFICATION_REQUEST_SUBMITTED", "VERIFICATION_REQUEST",
				saved.getRequestId().toString(), "Customer requested upgrade to VERIFIED");

		return toResponse(saved);
	}

	@Transactional(readOnly = true)
	public List<VerificationRequestResponse> listRequestsForCustomer(UUID customerUserId) {
		return verificationRequestRepository.findByUser_UserIdOrderByCreatedAtDesc(customerUserId).stream()
				.map(this::toResponse)
				.toList();
	}

	@Transactional(readOnly = true)
	public List<VerificationRequestResponse> listRequestsByStatus(VerificationRequestStatus status) {
		VerificationRequestStatus filter = status != null ? status : VerificationRequestStatus.PENDING;
		return verificationRequestRepository.findByStatusOrderByCreatedAtAsc(filter).stream()
				.map(this::toResponse)
				.toList();
	}

	@Transactional
	public VerificationRequestResponse approveRequest(UUID requestId, UUID adminUserId) {
		VerificationRequest request = findPendingRequest(requestId);
		User admin = userRepository.findById(adminUserId)
				.orElseThrow(() -> new ResourceNotFoundException("Admin user not found: " + adminUserId));

		User customer = request.getUser();
		customer.setVerificationLevel(VerificationLevel.VERIFIED);
		userRepository.save(customer);

		request.setStatus(VerificationRequestStatus.APPROVED);
		request.setReviewedBy(admin);
		request.setReviewedAt(Instant.now());
		VerificationRequest saved = verificationRequestRepository.save(request);

		auditService.record(adminUserId, "VERIFICATION_APPROVED", "VERIFICATION_REQUEST",
				saved.getRequestId().toString(),
				"Approved upgrade to VERIFIED for user " + customer.getUserId());

		return toResponse(saved);
	}

	@Transactional
	public VerificationRequestResponse rejectRequest(UUID requestId, UUID adminUserId, String reason) {
		VerificationRequest request = findPendingRequest(requestId);
		User admin = userRepository.findById(adminUserId)
				.orElseThrow(() -> new ResourceNotFoundException("Admin user not found: " + adminUserId));

		request.setStatus(VerificationRequestStatus.REJECTED);
		request.setReviewedBy(admin);
		request.setRejectionReason(reason);
		request.setReviewedAt(Instant.now());
		VerificationRequest saved = verificationRequestRepository.save(request);

		auditService.record(adminUserId, "VERIFICATION_REJECTED", "VERIFICATION_REQUEST",
				saved.getRequestId().toString(),
				"Rejected upgrade for user " + request.getUser().getUserId()
						+ (reason != null && !reason.isBlank() ? ": " + reason : ""));

		return toResponse(saved);
	}

	private VerificationRequest findPendingRequest(UUID requestId) {
		VerificationRequest request = verificationRequestRepository.findById(requestId)
				.orElseThrow(() -> new ResourceNotFoundException("Verification request not found: " + requestId));
		if (request.getStatus() != VerificationRequestStatus.PENDING) {
			throw new InvalidOperationException("Verification request has already been reviewed");
		}
		return request;
	}

	private VerificationRequestResponse toResponse(VerificationRequest req) {
		return new VerificationRequestResponse(
				req.getRequestId(),
				req.getUser().getUserId(),
				req.getStatus(),
				req.getNotes(),
				req.getReviewedBy() != null ? req.getReviewedBy().getUserId() : null,
				req.getRejectionReason(),
				req.getCreatedAt(),
				req.getReviewedAt()
		);
	}
}
