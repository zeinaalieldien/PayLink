# Payment Idempotency in PayLink



## 1. Overview



PayLink uses idempotency to prevent the same payment request from being processed more than once.



This is important when a customer retries a request because of a network problem or does not receive the original response.



The system uses an `Idempotency-Key` supplied by the customer to identify repeated requests.



## 2. Idempotency Key



The payment creation endpoint requires the `Idempotency-Key` HTTP header:



`POST /api/payments`



The key is trimmed and validated by `PaymentProcessingService`. Its maximum accepted length is 100 characters.



The key is scoped to the customer. This means two different customers can use the same key without sharing the same payment record.



The database enforces uniqueness for the combination of:



- `customer_id`

- `idempotency_key`



## 3. Request Hash



PayLink also calculates a SHA-256 hash of the payment request.



Before calculating the hash, the service builds a canonical representation of the request:

- The biller ID and service ID are included.

- The amount is normalized to two decimal places.

- The promotion code is normalized to uppercase.

- Customer inputs are sorted and trimmed.



The hash is calculated using `IdempotencyService` with the operation name `PROCESS_PAYMENT` and the customer ID.



This allows PayLink to determine whether a repeated key represents the same request or a different request.



## 4. Repeated Requests



When a request arrives, PayLink looks for an existing payment using the customer ID and idempotency key.



There are two main cases:



### Same key and same request



If the stored request hash matches the new request hash:

- PayLink returns the existing payment.

- It does not create another payment record.

- It does not repeat wallet holding or biller dispatch.



This applies even if the existing payment has reached a status such as `UNKNOWN` or `COMPLETED`.



### Same key and different request



If the key already exists but the request hash is different, PayLink throws an `IdempotencyConflictException`.



This prevents a customer from accidentally using one key for two different payment requests.



## 5. Database Uniqueness



The database provides a unique constraint on `(customer_id, idempotency_key)`.



The constraint is defined in:



`V8__payment_idempotency_scope_and_request_hash.sql`



The migration:

1. Adds the `request_hash` column to the `payments` table.

2. Removes the previous idempotency index.

3. Adds the unique constraint `uk_payments_customer_idempotency`.



This provides persistent idempotency across application restarts. The system does not rely only on an in-memory key store.



## 6. Concurrent Requests



Two identical requests may arrive at almost the same time.



Both requests can initially check the database before either one has inserted a payment. To handle this race condition, PayLink uses the database unique constraint.



The process is:



1. Each request checks for an existing payment.

2. Both requests may initially find no matching record.

3. One request inserts the payment successfully.

4. The other request encounters a `DataIntegrityViolationException` because the unique constraint prevents a second record with the same customer and key.

5. The losing request loads the payment created by the winning request.

6. It compares the stored request hash with its own hash.

7. If the hashes match, it returns the existing payment. If they differ, it reports an idempotency conflict.



The payment entity also uses JPA `@Version` for optimistic version tracking.



## 7. Protection Against Repeated Side Effects



Idempotency checks happen before wallet and biller operations.



When PayLink identifies a replay, it returns the existing payment response instead of repeating:

- Wallet fund holding.

- Biller payment dispatch.

- Payment creation.



Wallet operations also use their own idempotency references for holding, settling, releasing, and refunding funds.



## 8. Main Implementation Files



All paths below are relative to `src/main/java/com/paylink/paylink/`.



- `payment/controller/PaymentController.java`

- `payment/service/PaymentProcessingService.java`

- `payment/service/PaymentLifecycleService.java`

- `payment/entity/Payment.java`

- `payment/repository/PaymentRepository.java`

- `common/idempotency/IdempotencyService.java`



**Database migration:**



- `src/main/resources/db/migration/V8__payment_idempotency_scope_and_request_hash.sql`



## 9. Summary



PayLink combines a customer-scoped idempotency key, a request hash, and a database unique constraint.



This ensures that repeated requests with the same key and payload return the original payment, while reuse of the key with a different payload is rejected. It also protects against concurrent duplicate payment creation and repeated payment side effects.


