# PayLink — Wallet, Double-Entry Ledger & Fee Strategy Documentation

**Scope:** Person 1 — Accounts, Wallet, Financial Ledger, Fees, Promotions & Agent Commissions (`V2`–`V5`).

---

## 1. Double-Entry Ledger Architecture

### Core Principles
Every wallet balance mutation in PayLink is executed inside a Spring `@Transactional` boundary and recorded in **`ledger_entries`** (`V4__ledger.sql`) by `LedgerService.recordDoubleEntry(...)`.

- **Balanced Journals:** Each operation generates a unique `journal_id` and writes **two** entries: one `DEBIT` and one `CREDIT` of the exact same positive `amount` (`Total Debits == Total Credits`).
- **Balance Snapshots:** Every `LedgerEntry` records `available_after` and `held_after` for its wallet at the moment of the transaction.
- **Available vs. Held Invariant (`NFR-1`):**
  $$\text{total\_balance} = \text{available\_balance} + \text{held\_balance}$$
  User (`CUSTOMER`) and agent (`AGENT_FLOAT`) wallets are protected by both domain checks in `Wallet.java` and MySQL `CHECK` constraints (`available_balance >= 0.00 AND held_balance >= 0.00`).
- **Concurrency & Deadlock Prevention:** `WalletServiceImpl` resolves wallet IDs via projection (`findWalletIdByOwnerKey`), acquires `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) locks in **deterministic ascending `wallet_id` order** (`lockWalletsInOrder(...)`), and verifies `Idempotency-Key` + SHA-256 `request_hash` (`409 Conflict` on payload mismatch, cached replay on match).
- **Customer & Agent Limits:** `AccountLimitService` (`validateAndConsumeCustomerLimit` and `validateAndConsumeAgentLimit`) runs inside the same database transaction as the wallet operation, so any failure (such as `InsufficientFundsException`) rolls back both the wallet mutation and the daily limit update. Agent limit breaches are recorded in `agent_limit_breaches` via `AgentLimitBreachRecorder` (`REQUIRES_NEW`).

### System Clearing Wallets (`V3__wallet.sql`)
To keep every journal strictly double-entry without `NULL` user-wallet unique-index issues in MySQL, `wallets` uses a non-null unique `owner_key` (`"<userId>:<walletType>"` or `"SYSTEM:<walletType>"`). Four system clearing wallets are seeded in `V3`:

| System Wallet | `owner_key` | Purpose |
| :--- | :--- | :--- |
| `SYS_TOPUP_CLEARING` | `SYSTEM:SYS_TOPUP_CLEARING` | Source contra account for simulated card top-ups |
| `SYS_BILLER_SETTLEMENT` | `SYSTEM:SYS_BILLER_SETTLEMENT` | Settlement destination for captured bill principal & source for completed refunds |
| `SYS_FEE_REVENUE` | `SYSTEM:SYS_FEE_REVENUE` | Collects PayLink service fees during `settleHoldWithFee` |
| `SYS_COMMISSION_EXPENSE` | `SYSTEM:SYS_COMMISSION_EXPENSE` | Expense contra account funding `AGENT_FLOAT` commissions |

### Balanced Journal Examples

| Operation | Debit Leg (`LedgerEntryType`) | Credit Leg (`LedgerEntryType`) | Effect on Customer / Agent Wallet |
| :--- | :--- | :--- | :--- |
| **Customer Top-Up** (`500.00`) | `SYS_TOPUP_CLEARING` (`TOPUP_CLEARING_DEBIT`) | Customer (`TOPUP_CREDIT`) | Customer `available +500.00` |
| **P2P Transfer** (`200.00`) | Sender (`P2P_DEBIT`) | Recipient (`P2P_CREDIT`) | Sender `available -200.00`, Recipient `+200.00` |
| **Agent Cash-In** (`300.00`, verified customer only per `FR-14`) | `AGENT_FLOAT` (`CASH_IN_DEBIT`) | Customer (`CASH_IN_CREDIT`) | Agent `available -300.00`, Customer `available +300.00` |
| **Agent Cash-Out** (`150.00`) | Customer (`CASH_OUT_DEBIT`) | `AGENT_FLOAT` (`CASH_OUT_CREDIT`) | Customer `available -150.00`, Agent `available +150.00` |
| **Hold Funds** (`102.50`) | Customer (`HOLD_DEBIT_AVAILABLE`) | Customer (`HOLD_CREDIT_HELD`) | Customer `available -102.50`, `held +102.50` (`total` unchanged) |
| **Release Hold** (`102.50`) | Customer (`RELEASE_HOLD_DEBIT`) | Customer (`RELEASE_HOLD_CREDIT`) | Customer `held -102.50`, `available +102.50` |
| **Settle Hold + Fee** (`100.00` + `2.50`) | 1) Customer (`SETTLE_CAPTURE_DEBIT`, `100.00`)<br>2) Customer (`FEE_CHARGE_DEBIT`, `2.50`) | 1) `SYS_BILLER_SETTLEMENT` (`SETTLE_CLEARING_CREDIT`, `100.00`)<br>2) `SYS_FEE_REVENUE` (`FEE_REVENUE_CREDIT`, `2.50`) | Customer `held -102.50` |
| **Support Refund** (`100.00`) | `SYS_BILLER_SETTLEMENT` (`REFUND_CLEARING_DEBIT`) | Customer (`REFUND_CREDIT`) | Customer `available +100.00` |
| **Agent Commission** (`40%` of `2.50` = `1.00`) | `SYS_COMMISSION_EXPENSE` (`COMMISSION_EXPENSE_DEBIT`) | `AGENT_FLOAT` (`COMMISSION_AGENT_CREDIT`) | Agent `available +1.00` |

---

## 2. Fee Strategy Pattern (`pricing/`)

### Strategy Interface & Implementations
Fee calculation uses the **Strategy Pattern** (`com.paylink.paylink.pricing.strategy`):

- **Interface:** `FeeCalculationStrategy`
  - `FeeStrategyType supports()`
  - `BigDecimal calculateFee(BigDecimal amount, FeeRule rule)`
- **Implementations (Spring `@Component` beans):**
  1. `FixedFeeStrategy` (`FIXED`) — Returns `rule.flatAmount` (e.g., `ELECTRICITY` and `WATER` = `2.50 EGP`).
  2. `PercentageMinFeeStrategy` (`PERCENTAGE_MIN`) — Computes `amount * ratePercent / 100` (`HALF_UP`, 2 decimals) and applies `max(calculated, rule.minFee)` (e.g., `MOBILE` = `1.5%`, minimum `1.00 EGP`).
  3. `TieredThresholdFeeStrategy` (`TIERED_THRESHOLD`) — Returns `rule.flatAmount` when `amount <= rule.thresholdAmount`, or `rule.aboveThresholdFee` when `amount > rule.thresholdAmount` (e.g., `INTERNET` = `2.00 EGP` for `<= 200.00 EGP`, `4.00 EGP` for `> 200.00 EGP`).
  4. `ZeroFeeStrategy` (`ZERO`) — Returns `0.00 EGP` (used initially for `P2P_TRANSFER`, `TOP_UP`, `CASH_IN`, and `CASH_OUT`).

### Dynamic MySQL Rules & Promotions
- `FeeService` injects `List<FeeCalculationStrategy>` and maps them by `FeeStrategyType`. Adding a new fee model only requires a new `FeeCalculationStrategy` bean—no changes to `FeeService`.
- All parameters are stored in `fee_rules` (`V5__fees_and_commissions.sql`) and can be updated at runtime by `ADMIN` via `PUT /api/admin/pricing/fee-rules/{category}` (audited in `audit_logs`).
- **Promotions (`promotions` table):**
  - If `promoCode` is supplied, `FeeService` validates that the promotion is `active`, `waiveFee == true`, within `[validFrom, validTo]`, and matches the `ServiceCategory` (or `serviceCategory == null` for all categories).
  - If no `promoCode` is supplied, `FeeService` checks for active `autoApply == true` promotions covering that category.
  - When a promotion applies, `discountAmount = originalFee`, `finalFee = 0.00`, and `totalAmount = baseAmount`.

### Agent Commission Rule (`CommissionService`)
- `DEFAULT_AGENT_COMMISSION` is seeded at **`40.00%`** in `commission_rules` (Admin-configurable via `PUT /api/admin/pricing/commission-rule`).
- Commission is calculated on the **actual collected fee** (`finalFee`), **not** the pre-promotion `originalFee`. If a promotion waives the fee (`collectedFee = 0.00`), the commission record is saved as `SKIPPED_NO_FEE` (`0.00 EGP`) and no wallet credit occurs.
- Commissions are awarded **only** when `SettlementStatus == SUCCEEDED`. Passing `FAILED`, `UNKNOWN`, or `REJECTED` throws `InvalidOperationException`.
- `agent_commissions.reference_id` has a `UNIQUE` constraint so a completed payment reference can never be commissioned twice.

---

## 3. Integration Guide for Payments, Billers & Disputes Teammates

### Recommended Payment Lifecycle Integration

1. **Bill Inquiry / Fee Preview (`FR-8`):**
   Call `FeeService.calculateFee(ServiceCategory, billAmount, promoCode)` (or `GET /api/fees/preview`). Display `baseAmount`, `finalFee`, and `totalAmount` to the customer.
2. **Pre-Biller Hold (`FR-12`):**
   Before calling any external `BillerAdapter`, call:
   `WalletService.holdFunds(customerUserId, new HoldRequest(quote.totalAmount(), paymentRef), idempotencyKey)`
   This validates the account is `ACTIVE`, consumes customer limits, locks the wallet, and moves `totalAmount` from `available_balance` to `held_balance`.
3. **Biller Confirmed `SUCCEEDED`:**
   - Capture held funds:
     `WalletService.settleHoldWithFee(actorUserId, walletId, quote.baseAmount(), quote.finalFee(), paymentRef, settleKey)`
   - If the payment was **agent-assisted**, credit agent commission:
     `CommissionService.processCommission(agentUserId, paymentRef, category, quote.finalFee(), SettlementStatus.SUCCEEDED, commKey)`
4. **Biller Confirmed `FAILED` (`FR-19`):**
   - Release held funds back to `available_balance`:
     `WalletService.releaseHold(actorUserId, new HoldResolutionRequest(walletId, quote.totalAmount(), paymentRef, "Biller failed"), releaseKey)`
   - Do **not** call `CommissionService` (or if called with `SettlementStatus.FAILED`, it will reject).
5. **Biller Timeout / `UNKNOWN` (`FR-13`):**
   - **Keep funds in `held_balance`.** Do **not** call `releaseHold`, `refundSettled`, or `processCommission` while payment status is `UNKNOWN`.
6. **Support-Approved Refund on Completed Payment (`FR-21`):**
   - Only after a `SUPPORT` (or `ADMIN`) employee approves a dispute on a `SUCCEEDED` payment:
     `WalletService.refundSettled(supportActorId, new SupportRefundRequest(customerUserId, refundAmount, paymentRef, reason), refundKey)`

### Practical API Request / Response Examples

#### 1. Fee Preview (`GET /api/fees/preview?serviceCategory=INTERNET&amount=250.00`)
```json
{
  "serviceCategory": "INTERNET",
  "baseAmount": 250.00,
  "originalFee": 4.00,
  "discountAmount": 0.00,
  "finalFee": 4.00,
  "totalAmount": 254.00,
  "appliedPromotionCode": null,
  "strategyType": "TIERED_THRESHOLD"
}
```

#### 2. Hold Funds (`POST /api/wallets/me/holds`, Header: `Idempotency-Key: hold-elec-1001`)
Request:
```json
{
  "amount": 102.50,
  "referenceId": "PAY-ELEC-1001"
}
```
Response:
```json
{
  "transactionId": "8f1d4b92-3b7e-4c4b-9e6c-12a4d5f8e901",
  "transactionType": "HOLD",
  "sourceWalletId": "c1a2b3d4-...",
  "targetWalletId": "c1a2b3d4-...",
  "amount": 102.50,
  "referenceId": "PAY-ELEC-1001",
  "status": "COMPLETED",
  "availableBalanceAfter": 897.50,
  "heldBalanceAfter": 102.50,
  "createdAt": "2026-12-13T21:45:00Z"
}
```

#### 3. Award Agent Commission (`POST /api/admin/pricing/commissions/award`, Header: `Idempotency-Key: comm-1001`)
Request:
```json
{
  "agentUserId": "a1b2c3d4-...",
  "referenceId": "PAY-ELEC-1001",
  "serviceCategory": "ELECTRICITY",
  "collectedFee": 2.50,
  "settlementStatus": "SUCCEEDED"
}
```
Response:
```json
{
  "commissionId": "d9e8f7a6-...",
  "agentUserId": "a1b2c3d4-...",
  "referenceId": "PAY-ELEC-1001",
  "serviceCategory": "ELECTRICITY",
  "collectedFee": 2.50,
  "commissionPercent": 40.00,
  "commissionAmount": 1.00,
  "status": "CREDITED",
  "walletTransactionId": "7c6b5a49-...",
  "createdAt": "2026-12-13T21:45:05Z"
}
```

---

## 4. Remaining Limitations

1. **MySQL 8.4 Trigger Privilege Constraint (`NFR-5`):** In the Docker and CI MySQL 8.4 configuration (`paylink_user` without `SUPER` privilege while binary logging is enabled), MySQL blocks `CREATE TRIGGER` inside Flyway (`Error 1419`). Ledger immutability is enforced in JPA/Hibernate via `@Immutable`, `updatable = false` on all columns, and `@PreUpdate` / `@PreRemove` throwing `IllegalStateException`. Database-level `REVOKE UPDATE, DELETE` or triggers can be applied by a DBA/`root` user outside Flyway if required.
2. **Payments & Disputes Modules Not Yet Implemented:** `WalletService` and `CommissionService` expose clean `referenceId`-based contracts and `SettlementStatus` enum so future Payments, Retry Worker, Disputes, and Reconciliation modules can integrate without modifying Person 1's `V2`–`V5` schema.
3. **ERD `roles_permissions` Compatibility:** `V2__accounts.sql` preserves and seeds `roles_permissions` for Phase 1 ERD compatibility, while runtime Spring Security uses simplified role-based authorization (`ROLE_CUSTOMER`, `ROLE_AGENT`, `ROLE_SUPPORT`, `ROLE_ADMIN`, `ROLE_REGULATOR`).
