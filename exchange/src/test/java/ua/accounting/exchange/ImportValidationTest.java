package ua.accounting.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;

class ImportValidationTest {
  final Exchange.Line original =
      new Exchange.Line(
          UUID.randomUUID(),
          "Картка",
          LocalDate.of(2025, 6, 1),
          "EXPENSE",
          new BigDecimal("12.50"),
          "Книги",
          "UAH");
  final Exchange exchange =
      new Exchange() {
        @Override
        List<Line> lines() {
          return List.of(original);
        }
      };

  Exchange.Line amount(String amount) {
    return new Exchange.Line(
        original.id(),
        original.account(),
        original.day(),
        original.kind(),
        new BigDecimal(amount),
        original.category(),
        original.currency());
  }

  @Test
  void recognizesExistingAmountWithDifferentDecimalScale() {
    var preview = exchange.validate(List.of(amount("12.500")));
    assertEquals(1, preview.existing());
    assertEquals(1, preview.sample().size());
  }

  @Test
  void rejectsChangedAmountForExistingKey() {
    assertThrows(RuntimeException.class, () -> exchange.validate(List.of(amount("12.51"))));
  }

  @Test
  void rejectsDuplicateInputKeys() {
    assertThrows(RuntimeException.class, () -> exchange.validate(List.of(original, original)));
  }

  @Test
  void rejectsInvalidPrecisionAndNegativeAmounts() {
    for (String value : List.of("0", "-0.1", "12.501"))
      assertThrows(RuntimeException.class, () -> exchange.validate(List.of(amount(value))));
  }

  @Test
  void checksRequiredFieldsBeforeAmounts() {
    var invalid = new Exchange.Line(null, "", null, "", null, "", null);
    assertThrows(RuntimeException.class, () -> exchange.validate(List.of(invalid)));
  }

  @Test
  void newRowsAreNotMarkedExisting() {
    var fresh =
        new Exchange.Line(
            UUID.randomUUID(), "Cash", original.day(), "INCOME", BigDecimal.ONE, "Gift", null);
    assertEquals("UAH", fresh.currency());
    assertEquals(0, exchange.validate(List.of(fresh)).existing());
  }
}
