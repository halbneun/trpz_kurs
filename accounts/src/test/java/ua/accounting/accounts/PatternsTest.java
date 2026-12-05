package ua.accounting.accounts;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class PatternsTest {
  final LocalDate start = LocalDate.of(2026, 1, 31);

  @Test
  void flyweightSharesOneDescriptorPerCurrency() {
    var eur = CurrencyRegistry.of("EUR");
    assertSame(eur, CurrencyRegistry.of("eur"));
    assertSame(eur, ExchangeRates.currency("EUR"));
    assertSame(CurrencyRegistry.of("UAH"), CurrencyRegistry.of(null));
    assertEquals("EUR", eur.code());
    assertEquals(2, eur.fractionDigits());
    CurrencyRegistry.of("USD");
    assertTrue(CurrencyRegistry.size() <= CurrencyRegistry.SUPPORTED.size());
    assertThrows(ResponseStatusException.class, () -> CurrencyRegistry.of("GBP"));
  }

  @Test
  void flyweightKeepsAmountAndRateOutsideTheDescriptor() {
    var usd = CurrencyRegistry.of("USD");
    assertEquals(new BigDecimal("380.41"), usd.toUah(BigDecimal.TEN, new BigDecimal("38.0412")));
    assertEquals(new BigDecimal("390.00"), usd.toUah(BigDecimal.TEN, new BigDecimal("39")));
    assertEquals(new BigDecimal("12.35"), usd.round(new BigDecimal("12.345")));
    assertSame(usd, CurrencyRegistry.of("USD"));
  }

  @Test
  void prototypeCopyIsIndependentObjectWithSameDetails() {
    var rule = new Planning.Template(UUID.randomUUID(), 7, start, "EXPENSE", BigDecimal.TEN, "Оренда");
    var copy = rule.copy();
    assertNotSame(rule, copy);
    assertEquals(rule.toEntry(), copy.toEntry());
  }

  @Test
  void prototypeOccurrenceDoesNotChangeTemplate() {
    UUID id = UUID.randomUUID();
    var rule = new Planning.Template(id, 7, start, "INCOME", BigDecimal.ONE, "Зарплата");
    var march = rule.occurrence(LocalDate.of(2026, 3, 31));
    assertEquals(start, rule.day());
    assertEquals(id, rule.id());
    assertEquals(LocalDate.of(2026, 3, 31), march.day());
    assertEquals(id, march.rule());
    assertNotEquals(id, march.id());
    assertEquals(march.toEntry(), rule.copyFor(LocalDate.of(2026, 3, 31)));
    assertEquals("INCOME", march.kind());
    assertEquals(7, march.account());
    assertEquals(BigDecimal.ONE, march.amount());
    assertEquals("Зарплата", march.category());
  }

  @Test
  void plannerStoresReadableFailureReason() {
    assertEquals(
        "Немає курсу",
        Planning.reason(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Немає курсу")));
    assertEquals("IllegalStateException", Planning.reason(new IllegalStateException()));
    assertEquals(300, Planning.reason(new RuntimeException("x".repeat(500))).length());
  }

  @Test
  void validationRejectsIncompleteEntries() {
    assertThrows(RuntimeException.class, () -> Ledger.validate(null));
    var entry =
        new Ledger.Entry(UUID.randomUUID(), 1, start, "INCOME", new BigDecimal("5"), " Дохід ");
    assertEquals("Дохід", Ledger.validate(entry).category());
    assertEquals(new BigDecimal("5.00"), Ledger.validate(entry).amount());
    assertThrows(
        RuntimeException.class,
        () -> Ledger.validate(new Ledger.Entry(UUID.randomUUID(), 1, start, "GIFT", BigDecimal.ONE, "x")));
    assertThrows(RuntimeException.class, () -> Ledger.label(" "));
  }
}
