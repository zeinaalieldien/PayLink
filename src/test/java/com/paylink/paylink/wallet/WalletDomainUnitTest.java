package com.paylink.paylink.wallet;

import com.paylink.paylink.common.exception.IdempotencyConflictException;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.idempotency.IdempotencyRecord;
import com.paylink.paylink.common.idempotency.IdempotencyRecordRepository;
import com.paylink.paylink.common.idempotency.IdempotencyService;
import com.paylink.paylink.wallet.entity.Wallet;
import com.paylink.paylink.wallet.entity.WalletStatus;
import com.paylink.paylink.wallet.entity.WalletType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WalletDomainUnitTest {

	@Test
	void walletEnforcesAvailableHeldTotalInvariantAndRejectsNegativeOrInvalidMutations() {
		Wallet wallet = new Wallet();
		wallet.setWalletId(UUID.randomUUID());
		wallet.setWalletType(WalletType.CUSTOMER);
		wallet.setOwnerKey("u1:CUSTOMER");
		wallet.setStatus(WalletStatus.ACTIVE);

		wallet.creditAvailable(new BigDecimal("500.00"));
		assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("500.00");
		assertThat(wallet.getHeldBalance()).isEqualByComparingTo("0.00");
		assertThat(wallet.getTotalBalance()).isEqualByComparingTo("500.00");

		wallet.holdFunds(new BigDecimal("200.00"));
		assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("300.00");
		assertThat(wallet.getHeldBalance()).isEqualByComparingTo("200.00");
		assertThat(wallet.getTotalBalance()).isEqualByComparingTo("500.00");

		assertThatThrownBy(() -> wallet.debitAvailable(new BigDecimal("350.00")))
				.isInstanceOf(InsufficientFundsException.class);
		assertThatThrownBy(() -> wallet.holdFunds(new BigDecimal("350.00")))
				.isInstanceOf(InsufficientFundsException.class);

		wallet.releaseHold(new BigDecimal("50.00"));
		assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("350.00");
		assertThat(wallet.getHeldBalance()).isEqualByComparingTo("150.00");

		wallet.captureHeldFunds(new BigDecimal("150.00"));
		assertThat(wallet.getHeldBalance()).isEqualByComparingTo("0.00");
		assertThat(wallet.getTotalBalance()).isEqualByComparingTo("350.00");

		assertThatThrownBy(() -> wallet.releaseHold(new BigDecimal("10.00")))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> wallet.captureHeldFunds(new BigDecimal("10.00")))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> wallet.creditAvailable(BigDecimal.ZERO))
				.isInstanceOf(InvalidOperationException.class);

		wallet.setStatus(WalletStatus.FROZEN);
		assertThatThrownBy(() -> wallet.creditAvailable(new BigDecimal("10.00")))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("not active");
	}

	@Test
	void idempotencyServiceDetectsMissingKeyAndPayloadMismatch() {
		IdempotencyRecordRepository repo = mock(IdempotencyRecordRepository.class);
		IdempotencyService idempotencyService = new IdempotencyService(repo, new ObjectMapper());
		UUID actorId = UUID.randomUUID();

		assertThatThrownBy(() -> idempotencyService.findReplay("  ", "hash", String.class))
				.isInstanceOf(InvalidOperationException.class);

		String hashA = idempotencyService.hashRequest("TOP_UP", actorId, "100.00");
		String hashB = idempotencyService.hashRequest("TOP_UP", actorId, "200.00");

		IdempotencyRecord existing = new IdempotencyRecord();
		existing.setIdempotencyKey("key-1");
		existing.setRequestHash(hashA);
		existing.setResponseBody("\"ok\"");
		when(repo.findByKeyForUpdate("key-1")).thenReturn(Optional.of(existing));

		assertThat(idempotencyService.findReplay("key-1", hashA, String.class)).contains("ok");
		assertThatThrownBy(() -> idempotencyService.findReplay("key-1", hashB, String.class))
				.isInstanceOf(IdempotencyConflictException.class);
	}
}
