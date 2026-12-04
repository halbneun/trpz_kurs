package ua.accounting.accounts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class CurrencyRegistry {
  record CurrencyInfo(String code, String symbol, int fractionDigits) {
    BigDecimal round(BigDecimal amount) {
      return amount.setScale(fractionDigits, RoundingMode.HALF_UP);
    }

    BigDecimal toUah(BigDecimal amount, BigDecimal rate) {
      return of("UAH").round(amount.multiply(rate));
    }
  }

  static final Set<String> SUPPORTED = Set.of("UAH", "USD", "EUR");

  private static final Map<String, CurrencyInfo> POOL = new ConcurrentHashMap<>();

  private CurrencyRegistry() {}

  static CurrencyInfo of(String code) {
    String iso = code == null ? "UAH" : code.strip().toUpperCase(Locale.ROOT);
    if (!SUPPORTED.contains(iso)) throw Ledger.bad("Підтримуються UAH, USD та EUR");
    return POOL.computeIfAbsent(
        iso,
        key -> {
          Currency currency = Currency.getInstance(key);
          return new CurrencyInfo(
              key, currency.getSymbol(Locale.forLanguageTag("uk-UA")), currency.getDefaultFractionDigits());
        });
  }

  static int size() {
    return POOL.size();
  }
}
