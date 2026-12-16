package com.paylink.paylink.wallet.service;

import com.paylink.paylink.wallet.dto.WalletDtos.AgentCashRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldResolutionRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.LedgerEntryResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.P2PTransferRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.SupportRefundRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletType;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Core wallet and double-entry financial operations contract.
 */
public interface WalletService {

	WalletBalanceResponse getBalance(UUID userId, WalletType walletType);

	List<LedgerEntryResponse> getLedgerHistory(UUID userId, WalletType walletType);

	WalletOperationResponse topUpCustomer(UUID userId, TopUpRequest request, String idempotencyKey);

	WalletOperationResponse topUpAgentFloat(UUID agentUserId, TopUpRequest request, String idempotencyKey);

	WalletOperationResponse transferP2P(UUID senderUserId, P2PTransferRequest request, String idempotencyKey);

	WalletOperationResponse agentCashIn(UUID agentUserId, AgentCashRequest request, String idempotencyKey);

	WalletOperationResponse agentCashOut(UUID agentUserId, AgentCashRequest request, String idempotencyKey);

	WalletOperationResponse holdFunds(UUID userId, HoldRequest request, String idempotencyKey);

	WalletOperationResponse releaseHold(UUID actorUserId, HoldResolutionRequest request, String idempotencyKey);

	WalletOperationResponse settleHold(UUID actorUserId, HoldResolutionRequest request, String idempotencyKey);

	WalletOperationResponse settleHoldWithFee(
			UUID actorUserId,
			UUID walletId,
			BigDecimal principalAmount,
			BigDecimal feeAmount,
			String referenceId,
			String idempotencyKey
	);

	WalletOperationResponse creditAgentCommission(
			UUID agentUserId,
			BigDecimal commissionAmount,
			String referenceId,
			String idempotencyKey
	);

	WalletOperationResponse refundSettled(UUID supportActorId, SupportRefundRequest request, String idempotencyKey);
}
