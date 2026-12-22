# Strategy pattern for fees

## 1. Problem
Each service category charges its fee differently: fixed (electricity, water), percentage with a minimum (mobile), tiered (internet), or free (top-up, P2P, cash-in, cash-out). New rules appear often. A growing `if/else` or `switch` inside `FeeService` would need editing every time, and it would be hard to test each rule alone.

## 2. Code before
```java
switch (category) {
    case ELECTRICITY, WATER -> fee = new BigDecimal("2.50");
    case MOBILE -> fee = amount.multiply(new BigDecimal("0.015")).max(BigDecimal.ONE);
    case INTERNET -> fee = amount.compareTo(new BigDecimal("200")) <= 0 ? TWO : FOUR;
    default -> fee = BigDecimal.ZERO;
}
```
Problems: values are hard-coded (the brief says configuration, not code), one class knows every rule, and every new rule edits tested code.

## 3. AI refactoring prompt and answer

**Prompt used:**

```
I am developing a Java Spring Boot digital wallet application called PayLink. The current fee calculation logic uses conditional statements to determine fees for different service categories.

I want to refactor this logic using the Strategy Design Pattern.

The solution must meet the following requirements:

1. Create a common FeeCalculationStrategy interface.
2. Implement separate strategies for fixed fees, percentage-based fees with a minimum, tiered fees, and zero fees.
3. Load all fee configuration values from the database using the existing FeeRule entity instead of hardcoding values.
4. Use BigDecimal for all monetary calculations.
5. Preserve accurate financial rounding using RoundingMode.HALF_UP.
6. Allow Spring to inject all strategy implementations.
7. Keep promotions and agent commission calculations separate from the fee calculation strategies.
8. Allow administrators to update fee rules without redeploying the application.
9. Keep the implementation compatible with the existing PayLink pricing package.

Provide a clean, maintainable implementation and explain how new fee calculation strategies can be added without modifying the main FeeService.
```

**AI answer (short summary):** TODO (write 2 lines: what the AI produced, for example an interface, four strategy classes and a map of strategies inside `FeeService`).

## 4. Critique of the AI answer
The proposed solution separates the fee algorithms well and follows the Open/Closed Principle. Points that needed attention:
- Money must use `BigDecimal` everywhere, never `double` or `float`.
- Percentage calculations must divide by 100 correctly and round with `HALF_UP`.
- Fee values must come from the `fee_rules` table, not from constants.
- The strategy lookup must handle a missing strategy type safely (`FeeService` throws a clear error if none is registered).
- Promotions must be applied after the original fee is calculated, so promotion logic is not mixed into the algorithms.
- Agent commission must stay in `CommissionService`.
- The code should reuse the existing PayLink entities, repositories and services instead of adding duplicate classes.

Most important: keep compatibility with the existing pricing module and do not touch unrelated wallet and transaction logic.

## 5. Final code
Interface, `pricing/strategy/FeeCalculationStrategy.java`:
```java
public interface FeeCalculationStrategy {
    FeeStrategyType supports();
    BigDecimal calculateFee(BigDecimal amount, FeeRule rule);
}
```

Implementations (all `@Component`):

| Class | Used for | Rule (values come from the `fee_rules` row) |
|---|---|---|
| `FixedFeeStrategy` | electricity, water | `flat_amount` (seeded as 2.50) |
| `PercentageMinFeeStrategy` | mobile | `rate_percent` (1.5) of the amount, not below `min_fee` (1.00) |
| `TieredThresholdFeeStrategy` | internet | `flat_amount` (2.00) up to `threshold_amount` (200), otherwise `above_threshold_fee` (4.00) |
| `ZeroFeeStrategy` | top-up, P2P, cash-in, cash-out | 0.00 |

How `FeeService` uses them:
1. Spring injects all strategies as a `List`; `FeeService` stores them in an `EnumMap<FeeStrategyType, FeeCalculationStrategy>`.
2. It loads the `FeeRule` of the service category from the database.
3. It calls the strategy that matches the rule's `strategy_type`.
4. An active promotion for the category is applied afterwards (the fee is waived).
5. Agent commission (40% of the final fee) is calculated separately by `CommissionService`.

Administrators change prices with `PUT /api/admin/pricing/fee-rules/{category}`, so no redeploy is needed.

## 6. Why Strategy fits PayLink
Different service categories need different fee algorithms. Instead of one service holding every rule, each algorithm lives in its own class.
1. **Maintainability:** each algorithm changes independently.
2. **Extensibility:** a new fee type does not rewrite `FeeService`.
3. **Configurability:** values are stored in the database and editable by administrators.
4. **Testability:** each strategy is tested alone with different amounts and rules (`FeeServiceUnitTest` checks 200.00 vs 200.01, the 1.00 minimum, and 1,000.00 giving 15.00).
5. **Separation of concerns:** fees, promotions and commission are separate components.

It follows the Open/Closed Principle: new strategies are added without changing the central service.

## 7. How to add a new fee type
1. Add the new value to `FeeStrategyType`.
2. Create a class that implements `FeeCalculationStrategy` and implement `calculateFee()`.
3. Mark it with `@Component`.
4. Add or update the matching row in the `fee_rules` table.
5. Add unit tests for normal, minimum, maximum and boundary cases.

`FeeService` discovers the new strategy through Spring dependency injection and does not change.

## 8. Pattern to folder

| Item | Folder |
|---|---|
| Strategy (fees) | `src/main/java/com/paylink/paylink/pricing/strategy/` |
| Fee service | `src/main/java/com/paylink/paylink/pricing/service/` |
| Fee entities | `src/main/java/com/paylink/paylink/pricing/entity/` |
| Pricing controllers | `src/main/java/com/paylink/paylink/pricing/controller/` |
| Pricing tests | `src/test/java/com/paylink/paylink/pricing/` |
