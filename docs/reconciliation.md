# PayLink — Reconciliation Module Documentation

**Scope:** Person 4 — Daily Settlement & Financial Reconciliation (`FR-23`, `V14__reconciliation.sql`).

---

## 1. Settlement CSV Format

PayLink accepts UTF-8 CSV settlement files (with optional UTF-8 BOM) using the following canonical 6-column schema:

```csv
biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
ELC-TX-9001,PAY-8F1C2A3B4D5E6F70,100.00,EGP,COMPLETED,2026-12-18T10:15:30Z
```

| Column | Required | Rules & Accepted Values |
| :--- | :--- | :--- |
| `biller_transaction_ref` | Yes | Biller-assigned transaction ID (non-blank, max 120 chars). |
| `payment_reference` | Yes | PayLink `PAY-...` reference (non-blank, max 100 chars). |
| `amount` | Yes | Positive decimal in bill principal currency (`> 0.00`, normalized to 2 decimal places). Compared against `payments.amount`. |
| `currency` | Yes | Must match `paylink.app.currency` (`EGP`). |
| `transaction_status` | Yes | Normalized to `COMPLETED` (`COMPLETED`, `SUCCEEDED`, `SUCCESS`, `PAID`, `SETTLED`), `FAILED` (`FAILED`, `FAIL`, `REFUSED`, `REJECTED`), or `PENDING` (`PENDING`, `ACCEPTED`, `UNKNOWN`, `PROCESSING`). |
| `transaction_date` | Yes | ISO-8601 instant (`2026-12-18T10:15:30Z`), local date-time (`2026-12-18T10:15:30`), or ISO date (`2026-12-18`, interpreted in `paylink.app.timezone`). |

- Empty files or files with an invalid header row are rejected (`400 Bad Request` / `InvalidOperationException`).
- Malformed or incomplete data rows are persisted with `valid = false` and `validation_error` in `settlement_records` and flagged as `INVALID_SETTLEMENT_RECORD` discrepancies during reconciliation rather than silently dropped.

---

## 2. Reconciliation Algorithm & Matching Rules

```mermaid
flowchart TD
    U["Upload CSV (billerCode, settlementDate, file)"] --> H["Compute SHA-256 hash"]
    H -->|"Same (biller_code, file_hash) exists"| DUP_UP["Return existing SettlementFile (duplicateUpload=true)"]
    H -->|"New file"| PARSE["Parse & validate rows; flag intra-file duplicate refs"]
    PARSE --> PERSIST_F["Persist settlement_files + settlement_records"]
    PERSIST_F --> RUN["Run Reconciliation (fileId)"]
    RUN -->|"ReconciliationRun exists for fileId"| REPLAY["Return existing report (idempotentReplay=true)"]
    RUN -->|"First run"| CMP["Compare valid non-duplicate rows vs payments for biller (+ optional date)"]
    CMP --> REV["Check PayLink COMPLETED/UNKNOWN payments missing in settlement"]
    REV --> SAVE["Persist reconciliation_runs + reconciliation_discrepancies"]
```

### Matching Rules
1. **Transaction Lookup:** Each valid, non-duplicate settlement row is matched to PayLink's `payments` table by `payment_reference` scoped to the biller (`biller_id`).
2. **Principal Amount Comparison:** `settlement_records.amount` is compared against `payments.amount` (bill principal before PayLink customer service fee).
3. **Status Consistency:**
   - Settlement `COMPLETED` matches PayLink `COMPLETED`.
   - Settlement `FAILED` matches PayLink `FAILED` or `REFUNDED` (since PayLink transitions failed payments to `REFUNDED` after releasing held funds).
   - Settlement `PENDING` matches PayLink `UNKNOWN` or `SENT_TO_BILLER`.
4. **Reverse Check (Missing in Settlement):** Any PayLink payment in scope with status `COMPLETED` or `UNKNOWN` that does not appear in the settlement file is flagged as `MISSING_IN_SETTLEMENT`.

---

## 3. Discrepancy Types & Financial Safety Rules

| Discrepancy Type | Meaning |
| :--- | :--- |
| `MISSING_IN_PAYLINK` | Transaction is in the biller settlement file but has no matching payment in PayLink for that biller. |
| `MISSING_IN_SETTLEMENT` | PayLink has a `COMPLETED` or `UNKNOWN` payment in scope that is absent from the biller's settlement file. |
| `AMOUNT_MISMATCH` | Settlement `amount` differs from PayLink `payments.amount`. |
| `STATUS_MISMATCH` | Settlement `transaction_status` conflicts with PayLink's `payments.status`. |
| `DUPLICATE_SETTLEMENT_RECORD` | Subsequent row in the same file repeats a `payment_reference` or `biller_transaction_ref`. |
| `INVALID_SETTLEMENT_RECORD` | Row failed field/format validation (missing fields, invalid decimal/date, unsupported currency/status). |

### Non-Negotiable Financial Safety Rules
- Reconciliation is strictly **read-only** against wallets and payments: it **never** modifies `wallets`, `ledger_entries`, or `payments` statuses.
- It **never** automatically refunds a payment or marks an `UNKNOWN` payment as `COMPLETED` based on a settlement mismatch.
- Original raw CSV content, parsed rows, payment records, and audit logs are preserved.
- Re-uploading the same file (`uk_settlement_files_biller_hash`) or re-running reconciliation for the same `file_id` (`uk_reconciliation_file`) is idempotent and returns the original report without duplicating discrepancies.

---

## 4. Report Structure

Persisted in `reconciliation_runs` (`V14__reconciliation.sql`) and returned by `ReconciliationReportResponse`:
- `reconciliationId`, `fileId`, `billerId`, `billerCode`, `fileName`, `settlementDate`, `processedAt`
- Counts: `totalSettlementRecords`, `matchedTransactions`, `missingPaylinkTransactions`, `missingSettlementTransactions`, `amountMismatches`, `statusMismatches`, `duplicateRecords`, `invalidRecords`
- `overallStatus`: `MATCHED`, `DISCREPANCIES_FOUND`, or `EMPTY` (valid empty settlement file with header only and zero discrepancies)
- `discrepancies`: ordered list of `DiscrepancyResponse` records.

---

## 5. How Support & Admin Handle Discrepancies

1. **Upload & Run (`ROLE_ADMIN`):**
   - `POST /api/reconciliations/settlement-files?billerCode=ELECTROCO&settlementDate=2026-12-18` (multipart `file`)
   - `POST /api/reconciliations/files/{fileId}/run`
2. **Inspect Reports & Discrepancies (`ROLE_ADMIN`, `ROLE_SUPPORT`, `ROLE_REGULATOR`):**
   - `GET /api/reconciliations` (optional `?billerCode=...`) — list reconciliation history.
   - `GET /api/reconciliations/{reconciliationId}` — full report with discrepancies.
   - `GET /api/reconciliations/{reconciliationId}/discrepancies` (optional `?type=...`) — filter discrepancies.
   - `GET /api/reconciliations/discrepancies/{discrepancyId}` — inspect single discrepancy.
3. **Investigate & Record Review Decision (`ROLE_ADMIN`, `ROLE_SUPPORT`):**
   - Support investigates the flagged `paymentReference` / `billerTransactionRef` against PayLink payment history (`GET /api/payments/reference/{ref}`) and biller logs.
   - If a settled payment requires a customer refund, Support explicitly invokes the existing controlled refund endpoint (`POST /api/support/wallet-refunds`, `FR-21`).
   - Support/Admin records the investigation outcome on the discrepancy via `POST /api/reconciliations/discrepancies/{discrepancyId}/review` (`resolutionStatus`: `UNDER_REVIEW` or `RESOLVED`, plus `resolutionNotes`), which is audited in `audit_logs`.
