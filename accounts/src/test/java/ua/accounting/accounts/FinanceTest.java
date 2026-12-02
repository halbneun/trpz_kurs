package ua.accounting.accounts;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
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
