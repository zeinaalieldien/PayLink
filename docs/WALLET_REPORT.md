# PayLink — Wallet and Financial Management Report

This report explains how the Wallet, Ledger, Limits, Fees, Promotions, Agent Commissions, and Refunds modules work in the PayLink backend, based directly on the implemented code.

---

## 1. Wallet: Available Balance vs. Held Balance

**What it does:**  
Each wallet tracks two separate balances in `EGP` (default currency):
- **`availableBalance`**: money the user can spend, transfer, cash out, or hold right now.
- **`heldBalance`**: money reserved for a pending payment (such as a bill payment in progress). Held money cannot be spent again until it is either captured (settled) or released back to available.
- **`totalBalance`** (`getTotalBalance()`): `availableBalance + heldBalance`.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/wallet/entity/Wallet.java`
- `src/main/java/com/paylink/paylink/wallet/entity/WalletType.java` (`CUSTOMER`, `AGENT_FLOAT`, `SYS_TOPUP_CLEARING`, `SYS_BILLER_SETTLEMENT`, `SYS_FEE_REVENUE`, `SYS_COMMISSION_EXPENSE`)
- `src/main/java/com/paylink/paylink/wallet/entity/WalletStatus.java` (`ACTIVE`, `FROZEN`)

**How each `Wallet` method works:**  
Every mutation method first calls `requirePositive(amount)` (must be non-null and `> 0`) and `requireActive()` (status must be `ACTIVE`, otherwise throws `InvalidOperationException`).

1. **`creditAvailable(amount)`**: Adds `amount` to `availableBalance`. Used when receiving money (top-up, P2P credit, cash-in, cash-out, refund, commission, system clearing credit).
2. **`debitAvailable(amount)`**: Checks that `!walletType.isSystemWallet() && availableBalance < amount` — if a user or agent wallet does not have enough available money, it throws `InsufficientFundsException`. Otherwise subtracts `amount` from `availableBalance`. (System `SYS_*` clearing/expense wallets are allowed to go negative because they represent external/contra accounting accounts.)
3. **`holdFunds(amount)`**: Checks `availableBalance < amount` (throws `InsufficientFundsException` if insufficient). Subtracts `amount` from `availableBalance` and adds `amount` to `heldBalance`. Total balance stays unchanged.
4. **`releaseHold(amount)`**: Checks `heldBalance < amount` (throws `InvalidOperationException` if insufficient). Subtracts `amount` from `heldBalance` and adds `amount` back to `availableBalance`. Used when a pending payment fails.
5. **`captureHeldFunds(amount)`**: Checks `heldBalance < amount` (throws `InvalidOperationException` if insufficient). Subtracts `amount` from `heldBalance` permanently (without returning it to `availableBalance`). Used when a pending payment succeeds and settles.

**Why it was designed this way:**  
Keeping `availableBalance` and `heldBalance` in the same row with domain checks prevents double-spending while a payment is waiting for an external biller response, and ensures user/agent balances can never become negative.

---

## 2. Operations in `WalletServiceImpl`

**Files and classes:**  
- `src/main/java/com/paylink/paylink/wallet/service/WalletService.java`
- `src/main/java/com/paylink/paylink/wallet/service/WalletServiceImpl.java`
- `src/main/java/com/paylink/paylink/wallet/entity/WalletTransaction.java`
- `src/main/java/com/paylink/paylink/wallet/entity/WalletTransactionType.java`
- `src/main/java/com/paylink/paylink/ledger/entity/LedgerEntryType.java`

Every operation runs inside `@Transactional`, locks the involved wallets, records a `WalletTransaction` (`COMPLETED`), writes balanced `LedgerEntry` rows, saves an `AuditLog`, and stores the idempotency result.

| Operation | Debited Wallet | Credited Wallet | Ledger Entries Written (`DEBIT` / `CREDIT`) |
| :--- | :--- | :--- | :--- |
| **`topUpCustomer` / `topUpAgentFloat`** | `SYS_TOPUP_CLEARING` (`debitAvailable`) | Customer `CUSTOMER` or Agent `AGENT_FLOAT` (`creditAvailable`) | `TOPUP_CLEARING_DEBIT` / `TOPUP_CREDIT` |
| **`transferP2P`** | Sender `CUSTOMER` (`debitAvailable`) | Recipient `CUSTOMER` (`creditAvailable`) | `P2P_DEBIT` / `P2P_CREDIT` |
| **`agentCashIn`** | Agent `AGENT_FLOAT` (`debitAvailable`) | Verified Customer `CUSTOMER` (`creditAvailable`) | `CASH_IN_DEBIT` / `CASH_IN_CREDIT` |
| **`agentCashOut`** | Customer `CUSTOMER` (`debitAvailable`) | Agent `AGENT_FLOAT` (`creditAvailable`) | `CASH_OUT_DEBIT` / `CASH_OUT_CREDIT` |
| **`holdFunds`** | Customer `CUSTOMER` (`holdFunds`: moves `available` -> `held`) | Same Customer `CUSTOMER` | `HOLD_DEBIT_AVAILABLE` / `HOLD_CREDIT_HELD` |
| **`releaseHold`** | Customer `CUSTOMER` (`releaseHold`: moves `held` -> `available`) | Same Customer `CUSTOMER` | `RELEASE_HOLD_DEBIT` / `RELEASE_HOLD_CREDIT` |
| **`settleHold`** | Customer `CUSTOMER` (`captureHeldFunds` from `held`) | `SYS_BILLER_SETTLEMENT` (`creditAvailable`) | `SETTLE_CAPTURE_DEBIT` / `SETTLE_CLEARING_CREDIT` |
| **`settleHoldWithFee`** | Customer `CUSTOMER` (`captureHeldFunds(principal + fee)` from `held`) | `SYS_BILLER_SETTLEMENT` (`principal`), and if `fee > 0`, `SYS_FEE_REVENUE` (`fee`) | Journal 1: `SETTLE_CAPTURE_DEBIT` / `SETTLE_CLEARING_CREDIT` (`principal`)<br>Journal 2 (if `fee > 0`): `FEE_CHARGE_DEBIT` / `FEE_REVENUE_CREDIT` (`fee`) |
| **`creditAgentCommission`** | `SYS_COMMISSION_EXPENSE` (`debitAvailable`) | Agent `AGENT_FLOAT` (`creditAvailable`) | `COMMISSION_EXPENSE_DEBIT` / `COMMISSION_AGENT_CREDIT` |
| **`refundSettled`** | `SYS_BILLER_SETTLEMENT` (`debitAvailable`) | Customer `CUSTOMER` (`creditAvailable`) | `REFUND_CLEARING_DEBIT` / `REFUND_CREDIT` |

**Why it was designed this way:**  
Using internal `SYS_*` clearing/revenue/expense wallets means every single money movement (even top-ups, fees, commissions, and refunds) has both a source and a target wallet, keeping the double-entry ledger closed and balanced at all times.

---

## 3. Ledger (`LedgerService` and `LedgerEntry`)

**What it does:**  
Records an immutable audit trail of every wallet balance change using double-entry accounting.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/ledger/service/LedgerService.java`
- `src/main/java/com/paylink/paylink/ledger/entity/LedgerEntry.java`
- `src/main/java/com/paylink/paylink/ledger/entity/LedgerDirection.java` (`DEBIT`, `CREDIT`)
- `src/main/java/com/paylink/paylink/ledger/repository/LedgerEntryRepository.java`

**How `LedgerService.recordDoubleEntry` works step by step:**  
1. Validates `amount != null && amount > 0` (otherwise throws `InvalidOperationException`).
2. Generates a new `UUID journalId`.
3. Builds two `LedgerEntry` rows sharing that `journalId` and `amount`:
   - One `DEBIT` entry on `debitWallet` with `debitType`.
   - One `CREDIT` entry on `creditWallet` with `creditType`.
4. Snapshots each wallet's current `availableBalance` into `available_after` and `heldBalance` into `held_after`.
5. Saves both entries together via `ledgerEntryRepository.saveAll(List.of(debit, credit))` inside the same database transaction as the wallet update.

**What is stored in each row:**  
`entry_id`, `journal_id`, `wallet_id`, `wallet_transaction_id`, `reference_id`, `direction` (`DEBIT`/`CREDIT`), `entry_type`, `amount`, `available_after`, `held_after`, `created_at`.

**Why entries cannot be changed:**  
- `LedgerEntry` is annotated with `@Immutable` (Hibernate ignores updates) and every column has `updatable = false`.
- `@PreUpdate` and `@PreRemove` throw `IllegalStateException("Ledger entries are immutable and cannot be updated or deleted")`.
- Corrections are never done by editing rows; instead, new reversing entries (such as `RELEASE_HOLD` or `REFUND`) are appended.

---

## 4. Concurrency and Locking

**What it does:**  
Prevents race conditions, negative balances, double-spending, and database deadlocks when multiple requests hit the same wallets at the same time.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/wallet/repository/WalletRepository.java` (`findByIdForUpdate`)
- `src/main/java/com/paylink/paylink/wallet/service/WalletServiceImpl.java` (`lockWalletsInOrder`, `lockWallet`)

**How it works step by step:**  
1. `WalletRepository.findByIdForUpdate(walletId)` runs `SELECT w FROM Wallet w WHERE w.walletId = :walletId` with `@Lock(LockModeType.PESSIMISTIC_WRITE)` (MySQL `SELECT ... FOR UPDATE`).
2. When an operation touches 2 or 3 wallets (for example P2P transfer, cash-in/out, `settleHoldWithFee`), `lockWalletsInOrder(UUID... walletIds)` deduplicates the IDs (`distinct()`), sorts them in ascending UUID order (`sorted()`), and locks them one by one in that deterministic order.
3. Only after the wallet rows are locked does the service check balances, check idempotency, mutate balances, and write ledger entries.

**Why this prevents negative balances and deadlocks:**  
- **No negative balances:** Two concurrent threads trying to spend the last 100.00 EGP serialize on the row lock. Thread 1 holds 100.00 and commits (`available = 0.00`). Thread 2 then reads the committed `available = 0.00` and fails with `InsufficientFundsException`.
- **No deadlocks:** If Alice sends to Bob at the exact same moment Bob sends to Alice, both threads sort `(aliceWalletId, bobWalletId)` and lock the smaller UUID first, so a circular wait cannot happen.

---

## 5. Idempotency

**What it does:**  
Guarantees that retrying the same request (for example due to network timeouts or 100 parallel identical requests) executes the financial operation at most once.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/common/idempotency/IdempotencyService.java`
- `src/main/java/com/paylink/paylink/common/idempotency/IdempotencyRecord.java`
- `src/main/java/com/paylink/paylink/common/idempotency/IdempotencyRecordRepository.java` (`findByKeyForUpdate` with `PESSIMISTIC_WRITE`)
- `src/main/java/com/paylink/paylink/common/exception/IdempotencyConflictException.java`

**How it works step by step:**  
1. The caller must send the `Idempotency-Key` HTTP header (`requireValidKey` throws `InvalidOperationException` if missing/blank).
2. The service computes a SHA-256 `requestHash` from `operation + "|" + actorUserId + "|" + canonicalPayload`.
3. Inside the transaction (after acquiring wallet locks), `finalizeIdempotent` calls `idempotencyService.findReplay(...)`, which locks the `idempotency_records` row with `SELECT ... FOR UPDATE`.
4. **If the key does not exist:** The operation executes, and `saveResult(...)` persists the `requestHash`, `httpStatus`, and serialized JSON `responseBody`.
5. **If the key exists with the same `requestHash`:** The operation is skipped and the stored `WalletOperationResponse` is deserialized and returned.
6. **If the key exists with a different `requestHash`:** Throws `IdempotencyConflictException` (HTTP `409 Conflict`, code `IDEMPOTENCY_CONFLICT`).

**Why it was designed this way:**  
Checking idempotency under database locks inside the transaction ensures that even 100 simultaneous identical requests cannot race past the check and double-debit a wallet.

---

## 6. Verification Levels and Daily Limits

**What it does:**  
Enforces per-transaction bounds, customer daily spending limits by verification tier, and agent daily transaction limits, all configurable by Admin without redeployment.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/account/service/AccountLimitService.java`
- `src/main/java/com/paylink/paylink/account/entity/AccountTierLimit.java`
- `src/main/java/com/paylink/paylink/account/entity/User.java`
- `src/main/java/com/paylink/paylink/account/entity/AgentProfile.java`
- `src/main/java/com/paylink/paylink/account/entity/VerificationLevel.java` (`BASIC`, `VERIFIED`)

**How it works step by step:**  
- **Default seeded rules (`V2__accounts.sql`):**
  - `BASIC`: `daily_limit = 5000.00`, `min_transaction_amount = 5.00`, `max_transaction_amount = 10000.00`.
  - `VERIFIED`: `daily_limit = 30000.00`, `min_transaction_amount = 5.00`, `max_transaction_amount = 10000.00`.
- **Customer limit enforcement (`validateAndConsumeCustomerLimit`):**
  1. Checks user is `ACTIVE` (otherwise `AccountBlockedException`).
  2. Loads `AccountTierLimit` for `user.getVerificationLevel()`.
  3. Checks `minTransactionAmount <= amount <= maxTransactionAmount` (otherwise `LimitExceededException`).
  4. Resets `usedToday` to `0` if `limitUsageDate` is not today (using `Africa/Cairo` timezone).
  5. Checks `usedToday + amount <= dailyLimit` (otherwise `LimitExceededException`), then updates `dailyUsedAmount` and `limitUsageDate`.
  6. Called inside `transferP2P`, `agentCashOut`, and `holdFunds` in the same DB transaction so any later failure rolls back limit consumption.
- **Agent cash-in verification & limit:**
  - `agentCashIn` calls `accountService.requireVerifiedActiveCustomer(customerUserId)` — `BASIC` customers are rejected (`UnverifiedAccountException`, HTTP `403`).
  - `validateAndConsumeAgentLimit` checks the agent's `AgentProfile.dailyLimit`. If exceeded, it records an `AgentLimitBreach` via `AgentLimitBreachRecorder` (in a separate `REQUIRES_NEW` transaction) and throws `LimitExceededException`.

**Why it was designed this way:**  
Storing limits in `account_tier_limits` and `agent_profiles` lets Admins adjust limits at runtime, and consuming limits inside the financial transaction keeps limit counters consistent on rollbacks.

---

## 7. Fees: Strategy Pattern and Promotions

**What it does:**  
Calculates service fees dynamically from database rules using the Strategy pattern and applies active promotions (fee waivers).

**Files and classes:**  
- `src/main/java/com/paylink/paylink/pricing/strategy/FeeCalculationStrategy.java`
- `src/main/java/com/paylink/paylink/pricing/strategy/FixedFeeStrategy.java`
- `src/main/java/com/paylink/paylink/pricing/strategy/PercentageMinFeeStrategy.java`
- `src/main/java/com/paylink/paylink/pricing/strategy/TieredThresholdFeeStrategy.java`
- `src/main/java/com/paylink/paylink/pricing/strategy/ZeroFeeStrategy.java`
- `src/main/java/com/paylink/paylink/pricing/service/FeeService.java`
- `src/main/java/com/paylink/paylink/pricing/entity/FeeRule.java`, `Promotion.java`, `ServiceCategory.java`, `FeeStrategyType.java`

**Each Strategy class:**  
1. **`FixedFeeStrategy` (`FIXED`)**: Returns `rule.getFlatAmount()` (e.g., `ELECTRICITY` and `WATER` = `2.50` EGP).
2. **`PercentageMinFeeStrategy` (`PERCENTAGE_MIN`)**: Computes `amount * ratePercent / 100` (rounded `HALF_UP` to 2 decimals) and returns `max(calculated, minFee)` (e.g., `MOBILE` = `1.5%`, minimum `1.00` EGP).
3. **`TieredThresholdFeeStrategy` (`TIERED_THRESHOLD`)**: If `amount <= thresholdAmount`, returns `flatAmount`; otherwise returns `aboveThresholdFee` (e.g., `INTERNET` = `2.00` EGP for `<= 200.00`, `4.00` EGP for `> 200.00`).
4. **`ZeroFeeStrategy` (`ZERO`)**: Always returns `0.00` EGP (used for `P2P_TRANSFER`, `TOP_UP`, `CASH_IN`, `CASH_OUT`).

**How `FeeService.calculateFee` works:**  
1. Spring injects `List<FeeCalculationStrategy>` into `FeeService`, which indexes them in an `EnumMap<FeeStrategyType, FeeCalculationStrategy>`.
2. Loads `FeeRule` for the `ServiceCategory` from `fee_rules`.
3. If `rule.isActive()`, looks up the matching strategy by `rule.getStrategyType()` and computes `originalFee`.
4. Calls `resolvePromotion(category, promoCode)`:
   - If `promoCode` is provided, validates it exists, is `active`, `waiveFee == true`, within `[validFrom, validTo]`, and matches `category` (or `serviceCategory == null` for all categories).
   - Otherwise, checks `findByAutoApplyTrueAndActiveTrue()` for an applicable auto-apply promotion.
5. If a promotion applies, `discountAmount = originalFee`, `finalFee = 0.00`, and `totalAmount = amount + finalFee`.

**Why it was designed this way:**  
The Strategy pattern + database-driven `FeeRule`s allow Admins to change fee formulas or add promotions at runtime without editing code or redeploying.

---

## 8. Agent Commission

**What it does:**  
Calculates and credits the agent's 40% share of the actual collected fee after a payment succeeds.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/pricing/service/CommissionService.java`
- `src/main/java/com/paylink/paylink/pricing/entity/CommissionRule.java`, `AgentCommission.java`, `CommissionStatus.java`, `SettlementStatus.java`

**How `CommissionService.processCommission` works step by step:**  
1. Rejects any status other than `SettlementStatus.SUCCEEDED` (`InvalidOperationException`) — `FAILED` or `UNKNOWN` payments never earn commission.
2. Checks `agentCommissionRepository.findByReferenceId(referenceId)` so the same `referenceId` cannot be awarded twice (returns existing record if already processed).
3. Verifies the target user is an `ACTIVE` `AGENT`.
4. Loads `DEFAULT_AGENT_COMMISSION` (`40.00%` seeded in `V5`).
5. Computes `commissionAmount = collectedFee * commissionPercent / 100` (rounded `HALF_UP` to 2 decimals). Because it uses `collectedFee`, if a promotion waived the fee to `0.00`, the commission is `0.00` (`SKIPPED_NO_FEE`).
6. If `commissionAmount > 0`, calls `walletService.creditAgentCommission(...)`, which debits `SYS_COMMISSION_EXPENSE`, credits `AGENT_FLOAT`, writes ledger entries, and sets status `CREDITED`.
7. Saves `AgentCommission` and records an `AuditLog`.

**Why it was designed this way:**  
Tying commission to `SettlementStatus.SUCCEEDED` and the actual `collectedFee` prevents paying commissions on failed payments or waived fees, and the unique `reference_id` constraint prevents duplicate payouts.

---

## 9. Refunds

**What it does:**  
Allows `SUPPORT` or `ADMIN` to refund a completed (settled) payment back to the customer's wallet safely, without allowing duplicate or excessive refunds.

**Files and classes:**  
- `src/main/java/com/paylink/paylink/wallet/service/WalletServiceImpl.java` (`refundSettled`)
- `src/main/java/com/paylink/paylink/wallet/repository/WalletTransactionRepository.java`
- `src/main/java/com/paylink/paylink/wallet/controller/SupportWalletRefundController.java`

**Validation rules in `refundSettled`:**  
1. Requires a valid `Idempotency-Key` header and active customer account.
2. Locks `SYS_BILLER_SETTLEMENT` and the customer's `CUSTOMER` wallet with `PESSIMISTIC_WRITE`.
3. Looks up a `SETTLE_CAPTURE` transaction matching `referenceId` and `sourceWallet = customerWallet`. If none exists, throws `ResourceNotFoundException` (HTTP `404`).
4. Sums all previous `REFUND` transactions for that `referenceId` (`sumAmountByTxTypeAndReferenceId`).
5. If `alreadyRefunded + request.amount > settledTx.getAmount()`, throws `InvalidOperationException("Refund exceeds paid amount")` (HTTP `400`).
6. Debits `SYS_BILLER_SETTLEMENT`, credits customer `CUSTOMER` wallet, records `REFUND` transaction, writes `REFUND_CLEARING_DEBIT` / `REFUND_CREDIT` ledger entries, and logs an audit entry.

**Why it was designed this way:**  
Checking the original `SETTLE_CAPTURE` amount and summing prior `REFUND`s under pessimistic locks stops Support from refunding an unpaid reference, refunding more than paid, or refunding twice with different `Idempotency-Key`s.

---

## 10. Database Tables

| Table (Migration) | Purpose | Main Columns |
| :--- | :--- | :--- |
| **`account_tier_limits`** (`V2`) | Customer tier limits | `tier_level` (PK), `daily_limit`, `min_transaction_amount`, `max_transaction_amount`, `updated_at` |
| **`agent_profiles`** (`V2`) | Agent daily limit & usage | `agent_user_id` (PK/FK), `daily_limit`, `daily_used_amount`, `usage_date`, `updated_at` |
| **`agent_limit_breaches`** (`V2`) | Audit of agent limit breaches | `breach_id` (PK), `agent_user_id` (FK), `attempted_amount`, `daily_limit_at_time`, `used_amount_at_time`, `created_at` |
| **`wallets`** (`V3`) | User, agent, and system wallets | `wallet_id` (PK), `user_id` (FK, nullable for `SYS_*`), `wallet_type`, `owner_key` (unique), `available_balance`, `held_balance`, `currency`, `status`, `updated_at` |
| **`wallet_transactions`** (`V3`) | High-level financial operations | `tx_id` (PK), `tx_type`, `source_wallet_id` (FK), `target_wallet_id` (FK), `amount`, `reference_id`, `status`, `idempotency_key`, `created_at` |
| **`idempotency_records`** (`V3`) | Cached idempotent responses | `idempotency_key` (PK), `actor_user_id`, `operation`, `request_hash`, `http_status`, `response_body`, `created_at` |
| **`ledger_entries`** (`V4`) | Immutable double-entry journal | `entry_id` (PK), `journal_id`, `wallet_id` (FK), `wallet_transaction_id` (FK), `reference_id`, `direction`, `entry_type`, `amount`, `available_after`, `held_after`, `created_at` |
| **`fee_rules`** (`V5`) | Dynamic fee rules by category | `rule_id` (PK), `service_category` (unique), `strategy_type`, `flat_amount`, `rate_percent`, `min_fee`, `threshold_amount`, `above_threshold_fee`, `active` |
| **`promotions`** (`V5`) | Fee-waiver promo codes/windows | `promotion_id` (PK), `code` (unique), `service_category`, `waive_fee`, `auto_apply`, `valid_from`, `valid_to`, `active` |
| **`commission_rules`** (`V5`) | Agent commission percentage | `rule_id` (PK), `rule_code` (unique), `commission_percent`, `active` |
| **`agent_commissions`** (`V5`) | Credited/skipped agent commissions | `commission_id` (PK), `agent_user_id` (FK), `reference_id` (unique), `service_category`, `collected_fee`, `commission_percent`, `commission_amount`, `status`, `wallet_transaction_id` (FK) |

---

## 11. REST API Endpoints

| Method | Path | Allowed Roles | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/wallets/me` | `CUSTOMER` | Get own wallet balance |
| `GET` | `/api/wallets/me/ledger` | `CUSTOMER` | Get own ledger history |
| `POST` | `/api/wallets/me/top-up` | `CUSTOMER` | Top up own wallet (simulated card) |
| `POST` | `/api/wallets/transfers` | `CUSTOMER` | P2P transfer to another customer |
| `POST` | `/api/wallets/me/holds` | `CUSTOMER` | Hold funds for a pending operation |
| `POST` | `/api/wallets/holds/release` | `ADMIN`, `SUPPORT` | Release held funds back to available |
| `POST` | `/api/wallets/holds/settle` | `ADMIN` | Capture held funds to settlement wallet |
| `GET` | `/api/agents/wallet/float` | `AGENT` | Get agent float balance |
| `GET` | `/api/agents/wallet/float/ledger` | `AGENT` | Get agent float ledger history |
| `POST` | `/api/agents/wallet/float/top-up` | `AGENT` | Top up agent float |
| `POST` | `/api/agents/wallet/cash-in` | `AGENT` | Cash-In from agent float to verified customer |
| `POST` | `/api/agents/wallet/cash-out` | `AGENT` | Cash-Out from customer to agent float |
| `POST` | `/api/support/wallet-refunds` | `SUPPORT`, `ADMIN` | Refund a settled payment to customer |
| `GET` | `/api/fees/preview` | Authenticated (`isAuthenticated()`) | Preview fee, promo discount, and total |
| `GET` | `/api/admin/pricing/fee-rules` | `ADMIN` | List all fee rules |
| `PUT` | `/api/admin/pricing/fee-rules/{category}` | `ADMIN` | Update fee rule for a category |
| `GET` | `/api/admin/pricing/promotions` | `ADMIN` | List all promotions |
| `POST` | `/api/admin/pricing/promotions` | `ADMIN` | Create a promotion |
| `PUT` | `/api/admin/pricing/promotions/{promotionId}` | `ADMIN` | Update a promotion |
| `GET` | `/api/admin/pricing/commission-rule` | `ADMIN` | Get default agent commission rule |
| `PUT` | `/api/admin/pricing/commission-rule` | `ADMIN` | Update default agent commission rule |
| `POST` | `/api/admin/pricing/commissions/award` | `ADMIN` | Award agent commission for a settled bill |
| `GET` | `/api/agents/commissions` | `AGENT` | List own agent commissions |

---

## 12. Automated Tests (Wallet, Ledger, Pricing)

- **`WalletDomainUnitTest`**: Unit tests `Wallet` balance invariants (`creditAvailable`, `debitAvailable`, `holdFunds`, `releaseHold`, `captureHeldFunds`, frozen wallet rejection, insufficient funds) and `IdempotencyService` replay/conflict hashing.
- **`WalletAndLedgerIntegrationTest`**: End-to-end MockMvc + MySQL tests for top-up, idempotency replay & `409` conflict, P2P transfer, atomic rollback on limit exceeded, hold/release/settle, Support refund, agent float top-up, Cash-In requiring `VERIFIED` customer (`403` for `BASIC`), Cash-Out, double-refund prevention, over-refund rejection, and unknown-reference refund (`404`).
- **`WalletConcurrencyIntegrationTest`**: Real MySQL multi-threaded tests: 100 parallel identical `holdFunds` requests with the same `Idempotency-Key` execute exactly once; 20 concurrent debits never make a wallet negative; bidirectional concurrent P2P transfers never deadlock.
- **`WalletBusinessRulesVerificationTest`**: Real MySQL verification of (1) balanced journals (`DEBIT == CREDIT`) and latest ledger balance snapshots, (2) two concurrent `holdFunds(100.00)` calls on a `100.00` balance with different keys (one succeeds, one throws `InsufficientFundsException`), (3) full electricity bill `350.00 + 2.50` fee + `1.00` agent commission across all 4 wallets, (4) failed payment hold/release restoring balances without negative `dailyUsedAmount`, and (5) refund-twice and over-refund rejection.
- **`LedgerImmutabilityIntegrationTest`**: Verifies JPA/Hibernate `@Immutable` prevents updates and `@PreRemove` throws `IllegalStateException` on deletion.
- **`FeeServiceUnitTest`**: Unit tests fixed, percentage-min, tiered-threshold, and zero strategies, promo code and auto-apply waivers, expired/invalid promo rejection, and rule updates.
- **`CommissionServiceTest`**: Unit tests 40% commission on `SUCCEEDED` payment, `0.00` commission (`SKIPPED_NO_FEE`) when fee was waived, and rejection for `FAILED` or `UNKNOWN` status.
- **`PricingAndCommissionIntegrationTest`**: End-to-end MockMvc + MySQL test for seeded fee previews, `403` RBAC on customer fee updates, `settleHoldWithFee` + 40% agent commission (`1.00`), rejection of commission on `FAILED` payment, and dynamic Water promo waiver.

---

## 13. Full Worked Example with Numbers

**Scenario:** Customer has `0.00`, tops up `500.00` EGP, and pays a `350.00` EGP Electricity bill (`2.50` EGP fee, total `352.50` EGP) through an Agent (`40%` commission = `1.00` EGP). All wallets start at `0.00`.

### Step 1: Customer Top-Up `500.00` (`topUpCustomer`)
- **Wallet balances after Step 1:**
  - Customer (`CUSTOMER`): `available = 500.00`, `held = 0.00`
  - `SYS_TOPUP_CLEARING`: `available = -500.00`, `held = 0.00`
- **Ledger entries (Journal J1):**
  - `DEBIT` | `SYS_TOPUP_CLEARING` | `TOPUP_CLEARING_DEBIT` | `500.00` | `available_after = -500.00`, `held_after = 0.00`
  - `CREDIT` | Customer (`CUSTOMER`) | `TOPUP_CREDIT` | `500.00` | `available_after = 500.00`, `held_after = 0.00`

### Step 2: Hold `352.50` for Electricity Bill (`holdFunds`)
- **Wallet balances after Step 2:**
  - Customer (`CUSTOMER`): `available = 147.50`, `held = 352.50`
- **Ledger entries (Journal J2):**
  - `DEBIT` | Customer (`CUSTOMER`) | `HOLD_DEBIT_AVAILABLE` | `352.50` | `available_after = 147.50`, `held_after = 352.50`
  - `CREDIT` | Customer (`CUSTOMER`) | `HOLD_CREDIT_HELD` | `352.50` | `available_after = 147.50`, `held_after = 352.50`

### Step 3: Settle Bill with Fee (`settleHoldWithFee`: principal `350.00`, fee `2.50`)
- **Wallet balances after Step 3:**
  - Customer (`CUSTOMER`): `available = 147.50`, `held = 0.00`
  - `SYS_BILLER_SETTLEMENT`: `available = 350.00`, `held = 0.00`
  - `SYS_FEE_REVENUE`: `available = 2.50`, `held = 0.00`
- **Ledger entries (Journal J3 & Journal J4):**
  - **Journal J3 (Principal `350.00`):**
    - `DEBIT` | Customer (`CUSTOMER`) | `SETTLE_CAPTURE_DEBIT` | `350.00` | `available_after = 147.50`, `held_after = 0.00`
    - `CREDIT` | `SYS_BILLER_SETTLEMENT` | `SETTLE_CLEARING_CREDIT` | `350.00` | `available_after = 350.00`, `held_after = 0.00`
  - **Journal J4 (Fee `2.50`):**
    - `DEBIT` | Customer (`CUSTOMER`) | `FEE_CHARGE_DEBIT` | `2.50` | `available_after = 147.50`, `held_after = 0.00`
    - `CREDIT` | `SYS_FEE_REVENUE` | `FEE_REVENUE_CREDIT` | `2.50` | `available_after = 2.50`, `held_after = 0.00`

### Step 4: Agent Commission `1.00` (`processCommission`, 40% of `2.50` on `SUCCEEDED`)
- **Wallet balances after Step 4:**
  - Customer (`CUSTOMER`): `available = 147.50`, `held = 0.00`
  - `SYS_BILLER_SETTLEMENT`: `available = 350.00`, `held = 0.00`
  - `SYS_FEE_REVENUE`: `available = 2.50`, `held = 0.00`
  - Agent (`AGENT_FLOAT`): `available = 1.00`, `held = 0.00`
  - `SYS_COMMISSION_EXPENSE`: `available = -1.00`, `held = 0.00`
- **Ledger entries (Journal J5):**
  - `DEBIT` | `SYS_COMMISSION_EXPENSE` | `COMMISSION_EXPENSE_DEBIT` | `1.00` | `available_after = -1.00`, `held_after = 0.00`
  - `CREDIT` | Agent (`AGENT_FLOAT`) | `COMMISSION_AGENT_CREDIT` | `1.00` | `available_after = 1.00`, `held_after = 0.00`
