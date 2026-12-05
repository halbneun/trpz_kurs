package ua.accounting.accounts;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FinanceTest {
  final LocalDate start = LocalDate.of(2026, 1, 1);
  final BigDecimal principal = new BigDecimal("1000.00");

  @Test
  void depositUsesActualDaysAndCapitalizesAtPeriodEnd() {
    var deposit =
        new Contracts.Contract(
            1, "Вклад", "DEPOSIT", principal, new BigDecimal("36.5"), start, 2, true, null);
    var rows = Contracts.calculate(deposit, Map.of(start.plusMonths(1), new BigDecimal("30.00")));
    assertEquals(new BigDecimal("31.00"), rows.getFirst().expected());
    assertEquals(new BigDecimal("-1.00"), rows.getFirst().difference());
    assertEquals(new BigDecimal("1031.00"), rows.getLast().principal());
  }

  @Test
  void bothRepaymentMethodsRepayEntirePrincipal() {
    for (String method : new String[] {"ANNUITY", "DIFFERENTIATED"}) {
      var loan =
          new Contracts.Contract(
              1, "Кредит", "LOAN", principal, new BigDecimal("12"), start, 3, false, method);
      var rows = Contracts.calculate(loan, Map.of());
      assertEquals(
          principal,
          rows.stream()
              .map(Contracts.Period::principalPayment)
              .reduce(BigDecimal.ZERO, BigDecimal::add));
      assertEquals(new BigDecimal("10.00"), rows.getFirst().expected());
      assertTrue(rows.getLast().expected().compareTo(rows.getFirst().expected()) < 0);
      assertEquals(
          new BigDecimal(method.equals("ANNUITY") ? "330.02" : "333.33"),
          rows.getFirst().principalPayment());
    }
  }

  @Test
  void occurrenceIdentityIsStableAcrossRetries() {
    var rule = new Planning.Template(UUID.randomUUID(), 1, start, "EXPENSE", principal, "Оренда");
    assertEquals(rule.copyFor(start), rule.copyFor(start));
    assertNotEquals(rule.copyFor(start).id(), rule.copyFor(start.plusMonths(1)).id());
  }

  @Test
  void rejectsAmountsWithFractionsOfAKopeck() {
    assertThrows(RuntimeException.class, () -> Ledger.money(new BigDecimal("12.345")));
    assertThrows(RuntimeException.class, () -> Ledger.money(BigDecimal.ZERO));
    assertEquals(new BigDecimal("12.30"), Ledger.money(new BigDecimal("12.3")));
  }

  @Test
  void monthEndReturnsToOriginalAnchorAfterLeapDay() {
    var jan = LocalDate.of(2024, 1, 31);
    var feb = Planning.Frequency.MONTHLY.following(jan, jan);
    assertEquals(LocalDate.of(2024, 2, 29), feb);
    assertEquals(LocalDate.of(2024, 3, 31), Planning.Frequency.MONTHLY.following(feb, jan));
    assertEquals(jan.plusDays(1), Planning.Frequency.DAILY.following(jan, jan));
    assertEquals(jan.plusDays(7), Planning.Frequency.WEEKLY.following(jan, jan));
  }

  @Test
  void onlyForwardStateTransitionsAreAllowed() {
    for (var current : Operations.State.values())
      for (var next : Operations.State.values()) {
        boolean expected =
            (current == Operations.State.PLANNED && next != current)
                || (current == Operations.State.POSTED && next == Operations.State.CANCELLED);
        assertEquals(expected, current.allows(next));
      }
  }

  @Test
  void descriptorIsSharedButRateIsNotPartOfDescriptor() {
    assertSame(ExchangeRates.currency("EUR"), ExchangeRates.currency("EUR"));
    assertNotEquals(ExchangeRates.currency("USD"), ExchangeRates.currency("EUR"));
    assertThrows(RuntimeException.class, () -> ExchangeRates.currency("XXX"));
  }

  @Test
  void quarterlyDepositEndsWithShortFinalInterval() {
    var plan =
        new Contracts.Contract(
            1,
            "Депозит",
            "DEPOSIT",
            principal,
            new BigDecimal("36.5"),
            LocalDate.of(2025, 1, 1),
            4,
            false,
            null,
            3);
    var rows = Contracts.calculate(plan, Map.of());
    assertEquals(2, rows.size());
    assertEquals(new BigDecimal("90.00"), rows.getFirst().expected());
    assertEquals(new BigDecimal("30.00"), rows.getLast().expected());
  }
}
