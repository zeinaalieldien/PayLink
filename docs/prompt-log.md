# PayLink - AI-Assisted Implementation Prompt Log

## Person 2 - Payment Processing

### Purpose

This document records AI-assisted implementation work for Person 2's payment-processing responsibilities in PayLink.

The entries summarize the implementation stages and known results. Unknown dates, authors, and review verdicts are left for completion rather than being assumed.

### Prompt Log

| Date | Author | Stage | Tool | Prompt Summary | Result | Verdict | Reason |
|---|---|---|---|---|---|---|---|
| [To be completed] | [To be completed] | Prompt 4 - Payment Idempotency | Antigravity IDE | Implement persistent payment idempotency using a customer-scoped `Idempotency-Key`. Repeated requests with the same key and payload should return the original payment, while a different payload should cause a conflict. | The inspected implementation uses a request hash, a customer-and-key database uniqueness constraint, and replay handling. Concurrent insert conflicts are handled by loading and checking the winning payment. | [To be completed: accepted / fixed / rejected] | [To be completed after reviewing the original prompt and AI output.] |
| [To be completed] | [To be completed] | Prompt 5 - Fraud Protection | Antigravity IDE | Implement fraud checks before wallet holding using the Chain of Responsibility Pattern. | The inspected implementation contains amount, velocity, and duplicate in-flight payment rules. Fraud rejections are audited and stop processing. The inspected fraud-rule package does not establish that a separate daily account-limit fraud rule is implemented. | [To be completed: accepted / fixed / rejected] | [To be completed after reviewing the original prompt and AI output.] |
| [To be completed] | [To be completed] | Prompt 6 - UNKNOWN Payment Retry | Antigravity IDE | Implement handling for uncertain biller responses, including bounded status-inquiry retries and resolution of UNKNOWN payments. | The inspected implementation includes a retry policy, scheduled status inquiries, retry leases, asynchronous callback handling, and escalation for reconciliation when resolution is not possible within the configured retry policy. | [To be completed: accepted / fixed / rejected] | [To be completed after reviewing the original prompt and AI output.] |
| [To be completed] | [To be completed] | Prompt 7 - Testing and Coverage | Antigravity IDE | Audit Person 2's modules, run tests, improve test coverage, and verify payment-processing behavior. | The recorded verification included 309 selected non-database tests passing at the audit stage, and 19 targeted payment tests passing after test repairs. Gateway coverage was improved through additional tests. Full database-dependent integration testing remained blocked because a local MySQL connection was unavailable. | [To be completed: accepted / fixed / rejected] | The targeted tests passed, but database-dependent integration testing still requires the database environment managed by the responsible team member. Complete review verdict after checking the original AI output. |

### Notes

1. The implementation summaries are based on the project code and test results inspected during the documentation process.
2. The original Antigravity prompts and complete AI responses were not available for independent verification while preparing this log.
3. No AI mistakes, human approvals, or review outcomes are claimed without supporting evidence.
4. Complete the date, author, verdict, and reason fields when the original prompt history and review decisions are available.
5. Test results should be updated if further tests are executed.

### Tool

The AI-assisted implementation tool recorded for these stages is **Antigravity IDE**.

---

## Person 3 - Biller Integration

# Prompt log: Person 3 (Joudy Moamen), Biller Integration

Dates of the 15 and 16 December work come from the author and the project file dates.

| Date | Author | Stage | Tool and model | Prompt | Summary of answer | Verdict (accepted, fixed, rejected) and why |
|---|---|---|---|---|---|---|
| 2026-12-15 | Joudy Moamen | ElectroCo v1 mock | Claude | *Exact prompt not saved (another account). Task:* mock ElectroCo REST/JSON API v1 | Code in the project: bill inquiry, payment, status query, error and slow-response scenarios, tests | Accepted: used in the project |
| 2026-12-15 | Joudy Moamen | AquaCo mock | Claude | *Exact prompt not saved (another account). Task:* mock AquaCo SOAP/XML biller | Code in the project: inquiry and payment, SOAP faults, 2 to 4 s delay, protection against XML external entities, tests | Accepted: used in the project |
| 2026-12-15 | Joudy Moamen | TopUpNet mock and callback | Claude | *Exact prompt not saved (another account). Task:* TopUpNet REST/JSON with async callback and duplicate handling, built like the ElectroCo mock | Code in the project: ACCEPTED then callback, duplicates ignored, conflicts rejected, tests | Accepted: used in the project |
| 2026-12-16 | Joudy Moamen | ElectroCo API v2 | Claude | *Exact prompt not saved (another account). Task:* v2 with new field names, piasters and signed requests, leaving v1 unchanged, tests without Docker or a database | Code in the project: v2 client, signer, piaster conversion, v2 mock, tests | Accepted: used in the project |
| 2026-12-17 | Joudy Moamen | Java version | AI upgrade tool in the code editor | *Exact prompt not saved (another account). Task:* Java version upgrade | Moved to Java 25 and reported 163 of 164 tests passing (the failure needed MySQL) | Rejected in the final code: the project targets Java 21 |
| 2026-12-17 | Joudy Moamen | Code review before push | Claude | "i have downloaded the repo and made my work (person3) can you check it and tell me if i can push it now tp the repo before person 2" | Advised not to push until the adapter defects were fixed | Accepted: asked for the fixes |
| 2026-12-17 | Joudy Moamen | TopUpNet adapter | Claude | "so if the problem is in the adapters can you solve it and send me zip file contining the correct adapters so i can replace it with the wrong adapter folder" | Registers the pending callback after ACCEPTED | Fixed: the first AI code never registered it, so callbacks would get 404 |
| 2026-12-17 | Joudy Moamen | AquaCo adapter | Claude | Same fix request | Reads the SOAP fault from the HTTP 500 body | Fixed: the first AI code lost the AquaCo error code |
| 2026-12-17 | Joudy Moamen | ElectroCo v2 adapter | Claude | Same fix request | Converts errors to BillerIntegrationException with a timeout flag | Fixed: the first AI code let ElectroCo errors and timeouts through unconverted |
| 2026-12-17 | Joudy Moamen | Adapter selection | Claude | Same fix request | Added BillerAdapterFactory and tests | Fixed: the first AI code had no way to select an adapter |
| 2026-12-17 | Joudy Moamen | Adapter notes | Claude | Same fix request | Moved the adapter notes to docs | Fixed: removed a leftover instruction to copy the package into the project |
| 2026-12-17 | Joudy Moamen | Documentation | Claude | *Exact prompt not saved (another account). Task:* documentation the brief requires for Person 3 | Pattern notes, ADR, change report, testing notes, report section, this log | Accepted: added to the repository |