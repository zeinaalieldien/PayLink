# PayLink — Requirements Specification

- **Course:** CS251 — Advanced Software Engineering (Cairo University — Faculty of Computers and Artificial Intelligence)
- **Repository:** https://github.com/zeinaalieldien/PayLink
- **Team:**
  - **Zeina Ali Eldien Reda** (`20240228`) — Quality & DevOps Lead
  - **Joudy Moamen** (`20240144`) — System Analyst & NFRs Lead
  - **Salma Mohamed** (`20240238`) — Architecture & Data Lead
  - **Alaa Ayman** (`20240108`) — Requirements & Product Lead


## Problem Summary

PayLink is a bill-payment and digital-wallet backend system that enables customers in Egypt to pay utility bills, including electricity, water, mobile top-ups, and internet services, through a digital wallet or an agent.

The system must process payments accurately and securely, manage wallet balances, apply service fees and payment limits, and integrate with different billers that may use different communication protocols and payment-processing behaviors.

A major challenge is ensuring that customers are never charged twice, that wallet balances never become negative, and that money is returned only when a payment is confirmed to have failed. The system must also handle delayed responses, timeouts, duplicate requests, asynchronous callbacks, and reconciliation discrepancies.

PayLink aims to provide a reliable, extensible, auditable, and maintainable backend that supports multiple billers and can be extended without affecting existing integrations.


## Stakeholders

| Stakeholder | Role / Interest |
| :--- | :--- |
| **Customers** | Register, manage their wallets, inquire about bills, make payments, receive notifications, and request refunds. |
| **Agents** | Perform payments on behalf of customers and receive commissions. |
| **Billers** | Receive bill-payment requests and confirm, reject, or asynchronously process payments. |
| **Administrators** | Manage billers, services, fees, payment limits, promotions, and system configuration. |
| **Customer Support Employees** | Investigate payments, access payment histories, and block or unblock accounts. |
| **Regulators** | Ensure financial transactions are traceable, auditable, secure, and compliant with applicable requirements. |
| **Management** | Monitor system performance, payment totals, fees, commissions, failures, and operational reliability. |
| **Engineering / Operations Team** | Maintain, deploy, test, monitor, and extend the system. |


## User Stories

### FR-1 — Customer Registration
- **Priority:** Must
- **Story:** As a customer, I want to register for a PayLink account with basic verification so that I can use the payment services.
- **Acceptance Criteria:**
  - **Given** that I am not registered and provide valid registration information,
  - **When** I submit my registration request,
  - **Then** the system creates my account with the basic verification level.

### FR-2 — Verification Upgrade
- **Priority:** Should
- **Story:** As a customer, I want to upgrade my verification level so that I can benefit from higher payment limits.
- **Acceptance Criteria:**
  - **Given** that I have an existing basic account and meet the verification requirements,
  - **When** my verification upgrade is approved,
  - **Then** my account is upgraded to verified and the applicable higher payment limits are applied.

### FR-3 — View Wallet Balance and History
- **Priority:** Must
- **Story:** As a customer, I want to view my available and held wallet balances and transaction history so that I can track my money.
- **Acceptance Criteria:**
  - **Given** that I am authenticated,
  - **When** I request my wallet information,
  - **Then** the system displays my available balance, held balance, and transaction history.

### FR-4 — Wallet Top-Up
- **Priority:** Must
- **Story:** As a customer, I want to top up my wallet using a simulated card payment or agent cash so that I can fund bill payments.
- **Acceptance Criteria:**
  - **Given** that I have a valid top-up request using a supported method,
  - **When** the top-up is processed successfully,
  - **Then** the system increases my wallet balance and records the transaction.

### FR-5 — Ledger-Based Balance Tracking
- **Priority:** Must
- **Story:** As a system administrator, I want every wallet balance change to be recorded in a ledger so that financial transactions are traceable, and balances are accurate.
- **Acceptance Criteria:**
  - **Given** that a wallet balance-changing transaction occurs,
  - **When** the transaction is processed,
  - **Then** the system creates a ledger entry and calculates the wallet balance from ledger entries rather than directly overwriting the balance.

### FR-6 — Biller Management
- **Priority:** Must
- **Story:** As an administrator, I want to add, edit, and disable billers and their services so that the available payment services remain manageable.
- **Acceptance Criteria:**
  - **Given** that I have administrator privileges,
  - **When** I add, edit, or disable a biller or service,
  - **Then** the system saves the changes and reflects the updated availability in the biller catalog.

### FR-7 — Browse Billers and Required Fields
- **Priority:** Must
- **Story:** As a customer, I want to view available billers and their required input fields so that I know what information is needed to inquire about a bill.
- **Acceptance Criteria:**
  - **Given** that billers and services are available in the catalog,
  - **When** I request the list of billers,
  - **Then** the system displays available billers, their services, and the required input fields for each service.

### FR-8 — Bill Inquiry and Fee Preview
- **Priority:** Must
- **Story:** As a customer, I want to inquire about my bill and see the bill amount, service fee, and total amount before payment so that I can make an informed payment decision.
- **Acceptance Criteria:**
  - **Given** that I provide valid biller-specific inquiry information,
  - **When** I request a bill inquiry,
  - **Then** the system retrieves the bill amount and calculates and displays the applicable service fee and total amount before payment.

### FR-9 — Pay a Bill Using Wallet
- **Priority:** Must
- **Story:** As a customer, I want to pay a bill using my wallet so that I can settle my bills conveniently.
- **Acceptance Criteria:**
  - **Given** that I have sufficient available wallet funds and the payment passes the required validations,
  - **When** I confirm the bill payment,
  - **Then** the system processes the payment through the appropriate biller integration and updates the payment status according to the payment lifecycle.

### FR-10 — Idempotent Payment Requests
- **Priority:** Must
- **Story:** As a customer, I want repeated payment requests with the same idempotency key to return the original result so that network retries do not cause duplicate charges.
- **Acceptance Criteria:**
  - **Given** that a payment request has already been processed using a specific idempotency key,
  - **When** the same request is submitted again using that key,
  - **Then** the system returns the original payment result without creating another payment or charging the customer again.

### FR-11 — Payment Lifecycle Enforcement
- **Priority:** Must
- **Story:** As a system, I want every payment to follow the defined payment lifecycle so that payment statuses remain valid and consistent.
- **Acceptance Criteria:**
  - **Given** that a payment is currently in a valid lifecycle state,
  - **When** a payment event occurs,
  - **Then** the system transitions the payment only if the transition is permitted by the defined lifecycle and rejects invalid transitions.

### FR-12 — Hold and Release Funds
- **Priority:** Must
- **Story:** As a customer, I want funds to be held before the biller is contacted and released if the payment fails so that my wallet balance remains accurate.
- **Acceptance Criteria:**
  - **Given** that my payment passes validation and I have sufficient funds,
  - **When** the payment is initiated,
  - **Then** the system holds the required amount before contacting the biller and releases the held funds if the payment fails.

### FR-13 — Timeout and Unknown Payment Handling
- **Priority:** Must
- **Story:** As a customer, I want timed-out payments to be handled and re-queried so that I know whether my payment succeeded without risking an incorrect refund.
- **Acceptance Criteria:**
  - **Given** that a biller does not respond within the configured timeout,
  - **When** the payment request times out,
  - **Then** the system changes the payment status to Unknown, keeps the funds held, and re-queries the biller according to the configured retry schedule.

### FR-14 — Agent Cash-In (Deposit to Customer Wallet)
- **Priority:** Must
- **Story:** As an agent, I want to accept physical cash from a customer and credit their PayLink wallet so that cash-based customers can fund their accounts.
- **Acceptance Criteria:**
  - **Given** that a customer account is active and verified and the agent has sufficient cash-in capacity,
  - **When** the agent submits a cash-in deposit for a valid amount,
  - **Then** the system credits the customer's available balance, records a ledger entry, and issues a confirmation receipt.

### FR-15 — Agent Cash-Out (Withdrawal from Customer Wallet)
- **Priority:** Must
- **Story:** As a customer, I want to withdraw cash from my wallet through an authorized agent so that I can convert my digital balance back to physical cash.
- **Acceptance Criteria:**
  - **Given** that my available balance covers the withdrawal amount and applicable agent fees,
  - **When** I authorize the cash-out request with the agent,
  - **Then** the system debits my available balance, updates the agent's float/record, and logs the transaction.

### FR-16 — Agent Commission Calculation
- **Priority:** Should
- **Story:** As an agent, I want to earn a commission on eligible completed transactions so that I am compensated for operating a PayLink point of sale.
- **Acceptance Criteria:**
  - **Given** that an agent-assisted transaction completes successfully under an active commission rule,
  - **When** the transaction is settled,
  - **Then** the system calculates and records the agent's commission according to the configured rule.

### FR-17 — Agent Daily Transaction Limits
- **Priority:** Must
- **Story:** As an admin, I want to enforce daily transaction limits per agent so that liquidity and operational risks remain controlled.
- **Acceptance Criteria:**
  - **Given** that an agent has reached their configured daily limit,
  - **When** the agent attempts another transaction exceeding the limit,
  - **Then** the system rejects the transaction and records the limit breach.

### FR-18 — Peer-to-Peer (P2P) Wallet Transfer
- **Priority:** Must
- **Story:** As a customer, I want to transfer funds directly to another PayLink wallet so that I can send money quickly to other users.
- **Acceptance Criteria:**
  - **Given** that I have sufficient available balance and the recipient wallet is active,
  - **When** I confirm a P2P transfer to the recipient,
  - **Then** the system debits my available balance, credits the recipient's available balance, and records matching ledger entries.

### FR-19 — Automatic Refund on Confirmed Payment Failure
- **Priority:** Must
- **Story:** As a customer, I want my held funds returned automatically if a payment is confirmed failed so that my balance is restored accurately.
- **Acceptance Criteria:**
  - **Given** that a payment has held funds and the biller confirms failure or reconciliation marks it failed,
  - **When** the failure is finalized,
  - **Then** the system releases the held funds back to my available balance and updates the payment status to Failed.

### FR-20 — Customer Payment Dispute Submission
- **Priority:** Should
- **Story:** As a customer, I want to submit a dispute on a payment so that discrepancies can be investigated by support.
- **Acceptance Criteria:**
  - **Given** that I have a recorded payment within the allowed dispute period,
  - **When** I submit a dispute with a reason and payment reference,
  - **Then** the system creates a dispute record linked to the payment and routes it for review.

### FR-21 — Support Manual Refund and Adjustment
- **Priority:** Should
- **Story:** As a support agent, I want to issue a refund or balance adjustment after verifying a valid dispute so that affected customers are compensated properly.
- **Acceptance Criteria:**
  - **Given** that an open dispute is verified against payment and biller records,
  - **When** I approve a refund or adjustment,
  - **Then** the system credits the customer's available balance, updates the payment/dispute status, and logs an audit entry.

### FR-22 — Automated Retry Worker for Unknown Payments
- **Priority:** Must
- **Story:** As the system, I want to automatically re-query billers for payments in Unknown status according to the retry schedule so that transient timeouts are resolved without manual effort.
- **Acceptance Criteria:**
  - **Given** that a payment is in Unknown status with funds held and retries remain within the configured schedule,
  - **When** a scheduled retry interval elapses,
  - **Then** the system queries the biller status and transitions the payment to Succeeded, Failed, or keeps it in Unknown until retries are exhausted.

### FR-23 — Daily Settlement and Reconciliation
- **Priority:** Must
- **Story:** As an admin, I want to reconcile internal payment records against biller settlement reports so that mismatches and unresolved Unknown payments are identified and resolved.
- **Acceptance Criteria:**
  - **Given** that a biller settlement report and internal payment records are available for a settlement period,
  - **When** reconciliation runs,
  - **Then** the system matches settled records, flags discrepancies or unresolved Unknown payments, and applies required balance adjustments.

### FR-24 — Biller Onboarding and Configuration
- **Priority:** Must
- **Story:** As an admin, I want to configure billers and their connection settings so that supported billers can be managed cleanly.
- **Acceptance Criteria:**
  - **Given** that I am authenticated as an admin with valid biller configuration details,
  - **When** I create or update a biller configuration,
  - **Then** the system saves the biller settings and makes the biller available according to its active status.

### FR-25 — Dynamic Fee Rule Configuration
- **Priority:** Should
- **Story:** As an admin, I want to configure transaction fees per biller or service type so that fee rules can be updated without changing core code.
- **Acceptance Criteria:**
  - **Given** that I am authenticated as an admin with valid fee rule parameters,
  - **When** I save a fee rule,
  - **Then** the system applies the updated fee rule to subsequent eligible transactions.

### FR-26 — Transaction Status Notifications
- **Priority:** Should
- **Story:** As a customer, I want to receive notifications when my payment or wallet transaction changes status so that I stay informed about my transactions.
- **Acceptance Criteria:**
  - **Given** that a payment or wallet transaction transitions to a new status,
  - **When** the status update is committed,
  - **Then** the system generates a notification containing the transaction reference, amount, and status.

### FR-27 — Audit Trail and Compliance Export
- **Priority:** Could
- **Story:** As a regulator, I want to export audit logs and transaction records for a given period so that compliance and integrity can be reviewed.
- **Acceptance Criteria:**
  - **Given** that I am authorized to access compliance records and specify a valid date range,
  - **When** I request an audit export,
  - **Then** the system produces an export of immutable audit and ledger records for that period.

### FR-28 — Biller Health and Circuit Breaker Control
- **Priority:** Could
- **Story:** As an admin, I want to monitor biller failure rates and pause routing to degraded billers so that cascading failures are prevented.
- **Acceptance Criteria:**
  - **Given** that a biller experiences repeated errors or timeouts exceeding the configured threshold,
  - **When** the circuit breaker opens for that biller,
  - **Then** the system stops sending new payment requests to that biller until recovery conditions are met.


## Non-Functional Requirements

| ID | Category | Requirement & Measurable Target | Verification Method |
| :--- | :--- | :--- | :--- |
| **NFR-1** | Correctness & Financial Integrity | Zero double-spending or lost funds: Every wallet mutation must use double-entry ledger records inside ACID database transactions. At all times, `total_balance == available_balance + held_balance`, and duplicate requests with the same `Idempotency-Key` must return the exact original result without re-debiting. | Automated concurrency & idempotency integration tests (100 parallel identical requests result in exactly 1 debit). |
| **NFR-2** | Performance & Latency | Fast internal processing: Internal API operations (wallet balance inquiry, fee calculation, P2P transfer, and payment initiation up to biller dispatch) must respond in less than 300 ms at p95 and less than 800 ms at p99 under a sustained load of
