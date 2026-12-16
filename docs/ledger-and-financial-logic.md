# Ledger and financial logic (Person 1: Wallet and Financial Management)

## 1. Wallets
Every wallet has two balances:
- `available_balance`: money the owner can spend now.
- `held_balance`: money reserved for a payment that is not confirmed yet.
- Total balance = available + held.

Wallet types: `CUSTOMER`, `AGENT_FLOAT`, and four system wallets:
`SYS_TOPUP_CLEARING`, `SYS_BILLER_SETTLEMENT`, `SYS_FEE_REVENUE`, `SYS_COMMISSION_EXPENSE`.
System wallets may go negative (they represent the outside world); customer and agent wallets never can.
This is enforced twice: in `Wallet.debitAvailable/holdFunds` (throws `InsufficientFundsException`) and by a `CHECK` constraint in `V3__wallet.sql`.

All amounts use `BigDecimal` / `DECIMAL(19,2)`. Floating point is never used.

## 2. Double-entry ledger
Every balance change calls `LedgerService.recordDoubleEntry`, which writes two rows in `ledger_entries` with the same `journal_id` and the same amount: one `DEBIT`, one `CREDIT`.
Each row stores `available_after` and `held_after`, a snapshot of the wallet after the change.
Rule: for every `journal_id`, sum(DEBIT) = sum(CREDIT).

Note: the wallet table holds the current balance and is updated in the same database transaction as the ledger rows. The ledger is the audit trail and can be used to verify the balance (the last entry's `available_after` / `held_after` must equal the wallet).

Ledger rows are immutable in the application (`@Immutable`, `@PreUpdate`/`@PreRemove` throw).

## 3. Money flows
| Operation | Debit | Credit |
|---|---|---|
| Top-up | `SYS_TOPUP_CLEARING` | customer available |
| Hold | customer available | customer held |
| Release hold | customer held | customer available |
| Settle (principal) | customer held | `SYS_BILLER_SETTLEMENT` |
| Settle (fee) | customer held | `SYS_FEE_REVENUE` |
| Agent commission | `SYS_COMMISSION_EXPENSE` | agent float |
| Refund of a settled payment | `SYS_BILLER_SETTLEMENT` | customer available |
| P2P transfer | sender available | recipient available |
| Cash-in / cash-out | agent float / customer | customer / agent float |

Example: electricity bill 350.00, fee 2.50.
1. Hold 352.50 (available -352.50, held +352.50).
2. Biller confirms: settle 350.00 to the settlement wallet and 2.50 to fee revenue (held -352.50).
3. Agent payment: commission = 40% x 2.50 = 1.00 credited to the agent from `SYS_COMMISSION_EXPENSE`.
4. Biller fails: release 352.50 (held -352.50, available +352.50).

## 4. Safety rules
- **Locking:** wallets are locked with `SELECT ... FOR UPDATE` in sorted UUID order, so two transfers in opposite directions cannot deadlock.
- **Idempotency:** each money operation needs an `Idempotency-Key`. The request is hashed (SHA-256). Same key + same payload returns the first result; same key + different payload returns 409.
- **Limits:** BASIC 5,000/day, VERIFIED 30,000/day, single payment 5 to 10,000 EGP (table `account_tier_limits`, editable by admin).
- **Audit:** every operation writes an audit log row.
- **Atomicity:** each operation is one `@Transactional` method; a failure rolls back balances, ledger and limit usage together.

## 5. Tests
- `WalletDomainUnitTest`: balance invariants, insufficient funds, frozen wallet.
- `WalletConcurrencyIntegrationTest`: 100 identical requests execute once; concurrent debits never make the balance negative; opposite transfers do not deadlock.
- `WalletAndLedgerIntegrationTest`: top-up, P2P, hold, release, settle, refund, agent cash-in/out.
- `LedgerImmutabilityIntegrationTest`: ledger rows cannot be changed through JPA.
