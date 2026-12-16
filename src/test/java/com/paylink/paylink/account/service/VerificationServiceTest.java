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
import com.paylink.paylink.common.exception.InvalidOperationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VerificationServiceTest {

	@Mock
	private UserRepository userRepository;
	@Mock
	private VerificationRequestRepository requestRepository;
	@Mock
	private AuditService auditService;

	private VerificationService service;

	@BeforeEach
	void setUp() {
		service = new VerificationService(userRepository, requestRepository, auditService);
	}

	@Test
	void submitUpgradeKeepsUserBasicAndCreatesPendingRequest() {
		User customer = buildUser(VerificationLevel.BASIC);
		when(userRepository.findById(customer.getUserId())).thenReturn(Optional.of(customer));
		when(requestRepository.existsByUser_UserIdAndStatus(customer.getUserId(), VerificationRequestStatus.PENDING))
				.thenReturn(false);
		when(requestRepository.save(any())).thenAnswer(inv -> {
			VerificationRequest req = inv.getArgument(0);
			req.setRequestId(UUID.randomUUID());
			return req;
		});

		VerificationRequestResponse response = service.submitUpgradeRequest(
				customer.getUserId(), new VerificationUpgradeRequest("National ID submitted")
		);

		assertThat(response.status()).isEqualTo(VerificationRequestStatus.PENDING);
		assertThat(customer.getVerificationLevel()).isEqualTo(VerificationLevel.BASIC);
		verify(auditService).record(eq(customer.getUserId()), eq("VERIFICATION_REQUEST_SUBMITTED"),
				eq("VERIFICATION_REQUEST"), any(), any());
	}

	@Test
	void rejectDuplicatePendingOrAlreadyVerifiedRequests() {
		User verified = buildUser(VerificationLevel.VERIFIED);
		when(userRepository.findById(verified.getUserId())).thenReturn(Optional.of(verified));

		assertThatThrownBy(() -> service.submitUpgradeRequest(verified.getUserId(), null))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("VERIFIED");

		User basic = buildUser(VerificationLevel.BASIC);
		when(userRepository.findById(basic.getUserId())).thenReturn(Optional.of(basic));
		when(requestRepository.existsByUser_UserIdAndStatus(basic.getUserId(), VerificationRequestStatus.PENDING))
				.thenReturn(true);

		assertThatThrownBy(() -> service.submitUpgradeRequest(basic.getUserId(), null))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("pending");
	}

	@Test
	void approveUpgradesUserToVerifiedAndRejectKeepsUserBasic() {
		User customer = buildUser(VerificationLevel.BASIC);
		User admin = buildUser(VerificationLevel.VERIFIED);

		VerificationRequest pending = new VerificationRequest();
		pending.setRequestId(UUID.randomUUID());
		pending.setUser(customer);
		pending.setStatus(VerificationRequestStatus.PENDING);

		when(requestRepository.findById(pending.getRequestId())).thenReturn(Optional.of(pending));
		when(userRepository.findById(admin.getUserId())).thenReturn(Optional.of(admin));
		when(requestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

		VerificationRequestResponse rejected = service.rejectRequest(
				pending.getRequestId(), admin.getUserId(), "Blurry ID"
		);
		assertThat(rejected.status()).isEqualTo(VerificationRequestStatus.REJECTED);
		assertThat(customer.getVerificationLevel()).isEqualTo(VerificationLevel.BASIC);
		verify(auditService).record(eq(admin.getUserId()), eq("VERIFICATION_REJECTED"),
				eq("VERIFICATION_REQUEST"), eq(pending.getRequestId().toString()), any());

		pending.setStatus(VerificationRequestStatus.PENDING);
		VerificationRequestResponse approved = service.approveRequest(pending.getRequestId(), admin.getUserId());
		assertThat(approved.status()).isEqualTo(VerificationRequestStatus.APPROVED);
		assertThat(customer.getVerificationLevel()).isEqualTo(VerificationLevel.VERIFIED);
		verify(auditService).record(eq(admin.getUserId()), eq("VERIFICATION_APPROVED"),
				eq("VERIFICATION_REQUEST"), eq(pending.getRequestId().toString()), any());
	}

	private User buildUser(VerificationLevel level) {
		User user = new User();
		user.setUserId(UUID.randomUUID());
		user.setStatus(AccountStatus.ACTIVE);
		user.setVerificationLevel(level);
		return user;
	}
}
