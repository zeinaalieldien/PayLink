package com.paylink.paylink.wallet.service;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.account.service.AccountLimitService;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.common.idempotency.IdempotencyService;
import com.paylink.paylink.ledger.entity.LedgerEntry;
import com.paylink.paylink.ledger.entity.LedgerEntryType;
import com.paylink.paylink.ledger.repository.LedgerEntryRepository;
import com.paylink.paylink.ledger.service.LedgerService;
import com.paylink.paylink.wallet.dto.WalletDtos.AgentCashRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldResolutionRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.LedgerEntryResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.P2PTransferRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.SupportRefundRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.Wallet;
import com.paylink.paylink.wallet.entity.WalletStatus;
import com.paylink.paylink.wallet.entity.WalletTransaction;
import com.paylink.paylink.wallet.entity.WalletTransactionStatus;
import com.paylink.paylink.wallet.entity.WalletTransactionType;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.repository.WalletRepository;
import com.paylink.paylink.wallet.repository.WalletTransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class WalletServiceImpl implements WalletService {

	private final WalletRepository walletRepository;
	private final WalletTransactionRepository transactionRepository;
	private final LedgerEntryRepository ledgerEntryRepository;
	private final UserRepository userRepository;
	private final AccountService accountService;
	private final AccountLimitService accountLimitService;
	private final LedgerService ledgerService;
	private final IdempotencyService idempotencyService;
	private final AuditService auditService;
	private final String defaultCurrency;

	public WalletServiceImpl(
			WalletRepository walletRepository,
			WalletTransactionRepository transactionRepository,
			LedgerEntryRepository ledgerEntryRepository,
			UserRepository userRepository,
			AccountService accountService,
			AccountLimitService accountLimitService,
			LedgerService ledgerService,
			IdempotencyService idempotencyService,
			AuditService auditService,
			@Value("${paylink.app.currency:EGP}") String defaultCurrency
	) {
		this.walletRepository = walletRepository;
		this.transactionRepository = transactionRepository;
		this.ledgerEntryRepository = ledgerEntryRepository;
		this.userRepository = userRepository;
		this.accountService = accountService;
		this.accountLimitService = accountLimitService;
		this.ledgerService = ledgerService;
		this.idempotencyService = idempotencyService;
		this.auditService = auditService;
		this.defaultCurrency = defaultCurrency;
	}

	@Override
	@Transactional
	public WalletBalanceResponse getBalance(UUID userId, WalletType walletType) {
		accountService.requireActiveUser(userId);
		Wallet wallet = ensureUserWallet(userId, walletType);
		return new WalletBalanceResponse(
				wallet.getWalletId(),
				userId,
				wallet.getWalletType(),
				wallet.getAvailableBalance(),
				wallet.getHeldBalance(),
				wallet.getTotalBalance(),
				wallet.getCurrency(),
				wallet.getStatus()
		);
	}

	@Override
	@Transactional
	public List<LedgerEntryResponse> getLedgerHistory(UUID userId, WalletType walletType) {
		accountService.requireActiveUser(userId);
		Wallet wallet = ensureUserWallet(userId, walletType);
		return ledgerEntryRepository.findByWallet_WalletIdOrderByCreatedAtDesc(wallet.getWalletId()).stream()
				.map(this::toLedgerResponse)
				.toList();
	}

	@Override
	@Transactional
	public WalletOperationResponse topUpCustomer(UUID userId, TopUpRequest request, String idempotencyKey) {
		return executeTopUp(userId, WalletType.CUSTOMER, "TOP_UP", request, idempotencyKey);
	}

	@Override
	@Transactional
	public WalletOperationResponse topUpAgentFloat(UUID agentUserId, TopUpRequest request, String idempotencyKey) {
		return executeTopUp(agentUserId, WalletType.AGENT_FLOAT, "AGENT_FLOAT_TOP_UP", request, idempotencyKey);
	}

	@Override
	@Transactional
	public WalletOperationResponse transferP2P(UUID senderUserId, P2PTransferRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		if (senderUserId.equals(request.recipientUserId())) {
			throw new InvalidOperationException("Sender and recipient cannot be the same user");
		}
		String hash = idempotencyService.hashRequest(
				"P2P_TRANSFER",
				senderUserId,
				request.recipientUserId() + "|" + request.amount() + "|" + request.referenceId()
		);

		accountService.requireActiveUser(senderUserId);
		accountService.requireActiveUser(request.recipientUserId());

		UUID senderWalletId = ensureUserWalletId(senderUserId, WalletType.CUSTOMER);
		UUID recipientWalletId = ensureUserWalletId(request.recipientUserId(), WalletType.CUSTOMER);

		return executeLockedDualWallet(
				idempotencyKey, senderUserId, "P2P_TRANSFER", hash, 200,
				senderWalletId, recipientWalletId,
				locked -> {
					Wallet sender = locked.get(senderWalletId);
					Wallet recipient = locked.get(recipientWalletId);
					sender.debitAvailable(request.amount());
					accountLimitService.validateAndConsumeCustomerLimit(senderUserId, request.amount());
					recipient.creditAvailable(request.amount());
					walletRepository.save(sender);
					walletRepository.save(recipient);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.P2P_TRANSFER, sender, recipient,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							sender, LedgerEntryType.P2P_DEBIT,
							recipient, LedgerEntryType.P2P_CREDIT,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(senderUserId, "P2P_TRANSFER", "WALLET_TRANSACTION",
							tx.getTxId().toString(), "Transferred " + request.amount() + " to " + request.recipientUserId());
					return toOperationResponse(tx, sender);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse agentCashIn(UUID agentUserId, AgentCashRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				"AGENT_CASH_IN",
				agentUserId,
				request.customerUserId() + "|" + request.amount() + "|" + request.referenceId()
		);

		accountService.requireActiveUser(agentUserId);
		accountService.requireVerifiedActiveCustomer(request.customerUserId());

		UUID agentFloatWalletId = ensureUserWalletId(agentUserId, WalletType.AGENT_FLOAT);
		UUID customerWalletId = ensureUserWalletId(request.customerUserId(), WalletType.CUSTOMER);

		return executeLockedDualWallet(
				idempotencyKey, agentUserId, "AGENT_CASH_IN", hash, 200,
				agentFloatWalletId, customerWalletId,
				locked -> {
					accountLimitService.validateAndConsumeAgentLimit(agentUserId, request.amount());
					Wallet agentFloat = locked.get(agentFloatWalletId);
					Wallet customerWallet = locked.get(customerWalletId);
					agentFloat.debitAvailable(request.amount());
					customerWallet.creditAvailable(request.amount());
					walletRepository.save(agentFloat);
					walletRepository.save(customerWallet);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.CASH_IN, agentFloat, customerWallet,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							agentFloat, LedgerEntryType.CASH_IN_DEBIT,
							customerWallet, LedgerEntryType.CASH_IN_CREDIT,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(agentUserId, "AGENT_CASH_IN", "WALLET_TRANSACTION",
							tx.getTxId().toString(), "Cash-In " + request.amount() + " to " + request.customerUserId());
					return toOperationResponse(tx, customerWallet);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse agentCashOut(UUID agentUserId, AgentCashRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				"AGENT_CASH_OUT",
				agentUserId,
				request.customerUserId() + "|" + request.amount() + "|" + request.referenceId()
		);

		accountService.requireActiveUser(agentUserId);
		accountService.requireActiveUser(request.customerUserId());

		UUID customerWalletId = ensureUserWalletId(request.customerUserId(), WalletType.CUSTOMER);
		UUID agentFloatWalletId = ensureUserWalletId(agentUserId, WalletType.AGENT_FLOAT);

		return executeLockedDualWallet(
				idempotencyKey, agentUserId, "AGENT_CASH_OUT", hash, 200,
				customerWalletId, agentFloatWalletId,
				locked -> {
					Wallet customerWallet = locked.get(customerWalletId);
					Wallet agentFloat = locked.get(agentFloatWalletId);
					customerWallet.debitAvailable(request.amount());
					accountLimitService.validateAndConsumeCustomerLimit(request.customerUserId(), request.amount());
					accountLimitService.validateAndConsumeAgentLimit(agentUserId, request.amount());
					agentFloat.creditAvailable(request.amount());
					walletRepository.save(customerWallet);
					walletRepository.save(agentFloat);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.CASH_OUT, customerWallet, agentFloat,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							customerWallet, LedgerEntryType.CASH_OUT_DEBIT,
							agentFloat, LedgerEntryType.CASH_OUT_CREDIT,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(agentUserId, "AGENT_CASH_OUT", "WALLET_TRANSACTION",
							tx.getTxId().toString(), "Cash-Out " + request.amount() + " from " + request.customerUserId());
					return toOperationResponse(tx, customerWallet);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse holdFunds(UUID userId, HoldRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				"HOLD_FUNDS", userId, request.amount() + "|" + request.referenceId()
		);

		accountService.requireActiveUser(userId);
		UUID walletId = ensureUserWalletId(userId, WalletType.CUSTOMER);

		return executeLockedSingleWallet(
				idempotencyKey, userId, "HOLD_FUNDS", hash, 200, walletId,
				wallet -> {
					wallet.holdFunds(request.amount());
					accountLimitService.validateAndConsumeCustomerLimit(userId, request.amount());
					walletRepository.save(wallet);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.HOLD, wallet, wallet,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							wallet, LedgerEntryType.HOLD_DEBIT_AVAILABLE,
							wallet, LedgerEntryType.HOLD_CREDIT_HELD,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(userId, "FUNDS_HELD", "WALLET_TRANSACTION",
							tx.getTxId().toString(), "Held " + request.amount() + " ref=" + request.referenceId());
					return toOperationResponse(tx, wallet);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse releaseHold(UUID actorUserId, HoldResolutionRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				"RELEASE_HOLD", actorUserId,
				request.walletId() + "|" + request.amount() + "|" + request.referenceId()
		);

		return executeLockedSingleWallet(
				idempotencyKey, actorUserId, "RELEASE_HOLD", hash, 200, request.walletId(),
				wallet -> {
					wallet.releaseHold(request.amount());
					walletRepository.save(wallet);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.RELEASE_HOLD, wallet, wallet,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							wallet, LedgerEntryType.RELEASE_HOLD_DEBIT,
							wallet, LedgerEntryType.RELEASE_HOLD_CREDIT,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(actorUserId, "HOLD_RELEASED", "WALLET_TRANSACTION",
							tx.getTxId().toString(),
							"Released " + request.amount() + " ref=" + request.referenceId()
									+ (request.reason() != null ? " (" + request.reason() + ")" : ""));
					return toOperationResponse(tx, wallet);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse settleHold(UUID actorUserId, HoldResolutionRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				"SETTLE_HOLD", actorUserId,
				request.walletId() + "|" + request.amount() + "|" + request.referenceId()
		);

		UUID clearingWalletId = getSystemWalletId(WalletType.SYS_BILLER_SETTLEMENT);

		return executeLockedDualWallet(
				idempotencyKey, actorUserId, "SETTLE_HOLD", hash, 200,
				request.walletId(), clearingWalletId,
				locked -> {
					Wallet wallet = locked.get(request.walletId());
					Wallet clearing = locked.get(clearingWalletId);
					wallet.captureHeldFunds(request.amount());
					clearing.creditAvailable(request.amount());
					walletRepository.save(wallet);
					walletRepository.save(clearing);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.SETTLE_CAPTURE, wallet, clearing,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							wallet, LedgerEntryType.SETTLE_CAPTURE_DEBIT,
							clearing, LedgerEntryType.SETTLE_CLEARING_CREDIT,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(actorUserId, "HOLD_SETTLED", "WALLET_TRANSACTION",
							tx.getTxId().toString(), "Settled " + request.amount() + " ref=" + request.referenceId());
					return toOperationResponse(tx, wallet);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse settleHoldWithFee(
			UUID actorUserId,
			UUID walletId,
			BigDecimal principalAmount,
			BigDecimal feeAmount,
			String referenceId,
			String idempotencyKey
	) {
		idempotencyService.requireValidKey(idempotencyKey);
		BigDecimal normalizedFee = feeAmount != null ? feeAmount : BigDecimal.ZERO;
		if (principalAmount == null || principalAmount.compareTo(BigDecimal.ZERO) <= 0
				|| normalizedFee.compareTo(BigDecimal.ZERO) < 0) {
			throw new InvalidOperationException("Invalid principal or fee amount");
		}
		String hash = idempotencyService.hashRequest(
				"SETTLE_HOLD_WITH_FEE", actorUserId,
				walletId + "|" + principalAmount + "|" + normalizedFee + "|" + referenceId
		);

		UUID settlementWalletId = getSystemWalletId(WalletType.SYS_BILLER_SETTLEMENT);
		UUID feeWalletId = getSystemWalletId(WalletType.SYS_FEE_REVENUE);

		Map<UUID, Wallet> locked = normalizedFee.compareTo(BigDecimal.ZERO) > 0
				? lockWalletsInOrder(walletId, settlementWalletId, feeWalletId)
				: lockWalletsInOrder(walletId, settlementWalletId);

		return finalizeIdempotent(idempotencyKey, actorUserId, "SETTLE_HOLD_WITH_FEE", hash, 200, () -> {
			Wallet wallet = locked.get(walletId);
			Wallet clearing = locked.get(settlementWalletId);
			BigDecimal totalCapture = principalAmount.add(normalizedFee);
			wallet.captureHeldFunds(totalCapture);
			clearing.creditAvailable(principalAmount);
			walletRepository.save(wallet);
			walletRepository.save(clearing);

			WalletTransaction tx = saveTransaction(
					WalletTransactionType.SETTLE_CAPTURE, wallet, clearing,
					totalCapture, referenceId, idempotencyKey
			);
			ledgerService.recordDoubleEntry(
					wallet, LedgerEntryType.SETTLE_CAPTURE_DEBIT,
					clearing, LedgerEntryType.SETTLE_CLEARING_CREDIT,
					principalAmount, tx.getTxId(), referenceId
			);

			if (normalizedFee.compareTo(BigDecimal.ZERO) > 0) {
				Wallet feeRevenue = locked.get(feeWalletId);
				feeRevenue.creditAvailable(normalizedFee);
				walletRepository.save(feeRevenue);
				ledgerService.recordDoubleEntry(
						wallet, LedgerEntryType.FEE_CHARGE_DEBIT,
						feeRevenue, LedgerEntryType.FEE_REVENUE_CREDIT,
						normalizedFee, tx.getTxId(), referenceId
				);
			}

			auditService.record(actorUserId, "HOLD_SETTLED_WITH_FEE", "WALLET_TRANSACTION",
					tx.getTxId().toString(),
					"Settled principal=" + principalAmount + ", fee=" + normalizedFee + " ref=" + referenceId);
			return toOperationResponse(tx, wallet);
		});
	}

	@Override
	@Transactional
	public WalletOperationResponse creditAgentCommission(
			UUID agentUserId,
			BigDecimal commissionAmount,
			String referenceId,
			String idempotencyKey
	) {
		idempotencyService.requireValidKey(idempotencyKey);
		if (commissionAmount == null || commissionAmount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Commission amount must be positive");
		}
		String hash = idempotencyService.hashRequest(
				"COMMISSION_CREDIT", agentUserId, commissionAmount + "|" + referenceId
		);

		accountService.requireActiveUser(agentUserId);
		UUID agentFloatId = ensureUserWalletId(agentUserId, WalletType.AGENT_FLOAT);
		UUID expenseWalletId = getSystemWalletId(WalletType.SYS_COMMISSION_EXPENSE);

		return executeLockedDualWallet(
				idempotencyKey, agentUserId, "COMMISSION_CREDIT", hash, 200,
				expenseWalletId, agentFloatId,
				locked -> {
					Wallet expense = locked.get(expenseWalletId);
					Wallet agentFloat = locked.get(agentFloatId);
					expense.debitAvailable(commissionAmount);
					agentFloat.creditAvailable(commissionAmount);
					walletRepository.save(expense);
					walletRepository.save(agentFloat);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.COMMISSION_CREDIT, expense, agentFloat,
							commissionAmount, referenceId, idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							expense, LedgerEntryType.COMMISSION_EXPENSE_DEBIT,
							agentFloat, LedgerEntryType.COMMISSION_AGENT_CREDIT,
							commissionAmount, tx.getTxId(), referenceId
					);
					auditService.record(agentUserId, "AGENT_COMMISSION_CREDITED", "WALLET_TRANSACTION",
							tx.getTxId().toString(),
							"Credited commission " + commissionAmount + " ref=" + referenceId);
					return toOperationResponse(tx, agentFloat);
				}
		);
	}

	@Override
	@Transactional
	public WalletOperationResponse refundSettled(UUID supportActorId, SupportRefundRequest request, String idempotencyKey) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				"REFUND_SETTLED", supportActorId,
				request.customerUserId() + "|" + request.amount() + "|" + request.referenceId()
		);

		accountService.requireActiveUser(request.customerUserId());
		UUID customerWalletId = ensureUserWalletId(request.customerUserId(), WalletType.CUSTOMER);
		UUID clearingWalletId = getSystemWalletId(WalletType.SYS_BILLER_SETTLEMENT);

		return executeLockedDualWallet(
				idempotencyKey, supportActorId, "REFUND_SETTLED", hash, 200,
				clearingWalletId, customerWalletId,
				locked -> {
					WalletTransaction settledTx = transactionRepository
							.findFirstByTxTypeAndReferenceIdAndSourceWallet_WalletId(
									WalletTransactionType.SETTLE_CAPTURE,
									request.referenceId(),
									customerWalletId
							)
							.orElseThrow(() -> new ResourceNotFoundException(
									"No settled transaction found for referenceId: " + request.referenceId()
							));

					BigDecimal alreadyRefunded = transactionRepository.sumAmountByTxTypeAndReferenceId(
							WalletTransactionType.REFUND,
							request.referenceId()
					);
					if (alreadyRefunded.add(request.amount()).compareTo(settledTx.getAmount()) > 0) {
						throw new InvalidOperationException("Refund exceeds paid amount");
					}

					Wallet clearing = locked.get(clearingWalletId);
					Wallet customerWallet = locked.get(customerWalletId);
					clearing.debitAvailable(request.amount());
					customerWallet.creditAvailable(request.amount());
					walletRepository.save(clearing);
					walletRepository.save(customerWallet);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.REFUND, clearing, customerWallet,
							request.amount(), request.referenceId(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							clearing, LedgerEntryType.REFUND_CLEARING_DEBIT,
							customerWallet, LedgerEntryType.REFUND_CREDIT,
							request.amount(), tx.getTxId(), request.referenceId()
					);
					auditService.record(supportActorId, "REFUND_COMPLETED", "WALLET_TRANSACTION",
							tx.getTxId().toString(),
							"Refunded " + request.amount() + " to " + request.customerUserId()
									+ " ref=" + request.referenceId() + " reason=" + request.reason());
					return toOperationResponse(tx, customerWallet);
				}
		);
	}

	private WalletOperationResponse executeTopUp(
			UUID userId,
			WalletType walletType,
			String operation,
			TopUpRequest request,
			String idempotencyKey
	) {
		idempotencyService.requireValidKey(idempotencyKey);
		String hash = idempotencyService.hashRequest(
				operation, userId, request.amount() + "|" + request.cardReference()
		);

		accountService.requireActiveUser(userId);
		UUID userWalletId = ensureUserWalletId(userId, walletType);
		UUID clearingWalletId = getSystemWalletId(WalletType.SYS_TOPUP_CLEARING);

		return executeLockedDualWallet(
				idempotencyKey, userId, operation, hash, 200,
				clearingWalletId, userWalletId,
				locked -> {
					Wallet clearing = locked.get(clearingWalletId);
					Wallet target = locked.get(userWalletId);
					clearing.debitAvailable(request.amount());
					target.creditAvailable(request.amount());
					walletRepository.save(clearing);
					walletRepository.save(target);

					WalletTransaction tx = saveTransaction(
							WalletTransactionType.TOP_UP, clearing, target,
							request.amount(), request.cardReference(), idempotencyKey
					);
					ledgerService.recordDoubleEntry(
							clearing, LedgerEntryType.TOPUP_CLEARING_DEBIT,
							target, LedgerEntryType.TOPUP_CREDIT,
							request.amount(), tx.getTxId(), request.cardReference()
					);
					auditService.record(userId, operation, "WALLET_TRANSACTION",
							tx.getTxId().toString(), "Topped up " + request.amount());
					return toOperationResponse(tx, target);
				}
		);
	}

	//Helper functions
	private WalletOperationResponse executeLockedSingleWallet(
			String idempotencyKey,
			UUID actorId,
			String operation,
			String hash,
			int httpStatus,
			UUID walletId,
			java.util.function.Function<Wallet, WalletOperationResponse> work
	) {
		Wallet lockedWallet = lockWallet(walletId);
		return finalizeIdempotent(idempotencyKey, actorId, operation, hash, httpStatus,
				() -> work.apply(lockedWallet));
	}

	private WalletOperationResponse executeLockedDualWallet(
			String idempotencyKey,
			UUID actorId,
			String operation,
			String hash,
			int httpStatus,
			UUID firstWalletId,
			UUID secondWalletId,
			java.util.function.Function<Map<UUID, Wallet>, WalletOperationResponse> work
	) {
		Map<UUID, Wallet> locked = lockWalletsInOrder(firstWalletId, secondWalletId);
		return finalizeIdempotent(idempotencyKey, actorId, operation, hash, httpStatus,
				() -> work.apply(locked));
	}

	private WalletOperationResponse finalizeIdempotent(
			String idempotencyKey,
			UUID actorId,
			String operation,
			String hash,
			int httpStatus,
			Supplier<WalletOperationResponse> action
	) {
		Optional<WalletOperationResponse> replayAfterLock = idempotencyService.findReplay(
				idempotencyKey, hash, WalletOperationResponse.class
		);
		if (replayAfterLock.isPresent()) {
			return replayAfterLock.get();
		}
		WalletOperationResponse result = action.get();
		idempotencyService.saveResult(idempotencyKey, actorId, operation, hash, httpStatus, result);
		return result;
	}

	private Map<UUID, Wallet> lockWalletsInOrder(UUID... walletIds) {
		List<UUID> ordered = Arrays.stream(walletIds)
				.distinct()
				.sorted()
				.toList();
		Map<UUID, Wallet> locked = new LinkedHashMap<>();
		for (UUID id : ordered) {
			locked.put(id, lockWallet(id));
		}
		return locked;
	}

	private Wallet lockWallet(UUID walletId) {
		return walletRepository.findByIdForUpdate(walletId)
				.orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));
	}

	private UUID ensureUserWalletId(UUID userId, WalletType walletType) {
		String ownerKey = Wallet.ownerKeyForUser(userId, walletType);
		return walletRepository.findWalletIdByOwnerKey(ownerKey)
				.orElseGet(() -> ensureUserWallet(userId, walletType).getWalletId());
	}

	private Wallet ensureUserWallet(UUID userId, WalletType walletType) {
		String ownerKey = Wallet.ownerKeyForUser(userId, walletType);
		return walletRepository.findByOwnerKey(ownerKey).orElseGet(() -> {
			User user = userRepository.findById(userId)
					.orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
			Wallet wallet = new Wallet();
			wallet.setUser(user);
			wallet.setWalletType(walletType);
			wallet.setOwnerKey(ownerKey);
			wallet.setAvailableBalance(BigDecimal.ZERO);
			wallet.setHeldBalance(BigDecimal.ZERO);
			wallet.setCurrency(defaultCurrency);
			wallet.setStatus(WalletStatus.ACTIVE);
			return walletRepository.saveAndFlush(wallet);
		});
	}

	private UUID getSystemWalletId(WalletType systemType) {
		return walletRepository.findWalletIdByOwnerKey(Wallet.ownerKeyForSystem(systemType))
				.orElseThrow(() -> new ResourceNotFoundException("System wallet missing: " + systemType));
	}

	private WalletTransaction saveTransaction(
			WalletTransactionType type,
			Wallet source,
			Wallet target,
			BigDecimal amount,
			String referenceId,
			String idempotencyKey
	) {
		WalletTransaction tx = new WalletTransaction();
		tx.setTxType(type);
		tx.setSourceWallet(source);
		tx.setTargetWallet(target);
		tx.setAmount(amount);
		tx.setReferenceId(referenceId);
		tx.setStatus(WalletTransactionStatus.COMPLETED);
		tx.setIdempotencyKey(idempotencyKey != null ? idempotencyKey.trim() : null);
		return transactionRepository.save(tx);
	}

	private WalletOperationResponse toOperationResponse(WalletTransaction tx, Wallet primaryWallet) {
		return new WalletOperationResponse(
				tx.getTxId(),
				tx.getTxType(),
				tx.getSourceWallet().getWalletId(),
				tx.getTargetWallet().getWalletId(),
				tx.getAmount(),
				tx.getReferenceId(),
				tx.getStatus(),
				primaryWallet.getAvailableBalance(),
				primaryWallet.getHeldBalance(),
				tx.getCreatedAt()
		);
	}

	private LedgerEntryResponse toLedgerResponse(LedgerEntry entry) {
		return new LedgerEntryResponse(
				entry.getEntryId(),
				entry.getJournalId(),
				entry.getWallet().getWalletId(),
				entry.getWalletTransactionId(),
				entry.getReferenceId(),
				entry.getDirection(),
				entry.getEntryType(),
				entry.getAmount(),
				entry.getAvailableAfter(),
				entry.getHeldAfter(),
				entry.getCreatedAt()
		);
	}
}
