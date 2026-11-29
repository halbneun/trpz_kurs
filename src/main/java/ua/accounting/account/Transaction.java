package ua.accounting.account;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

public record Transaction(LocalDate date, Type type, BigDecimal amount, String category) {
    public enum Type { INCOME, EXPENSE }

    public Transaction {
        Objects.requireNonNull(date);
        Objects.requireNonNull(type);
        Objects.requireNonNull(amount);
        category = Objects.requireNonNull(category).strip();
        if (category.isEmpty()) {
            throw new IllegalArgumentException("Вкажіть категорію.");
        }
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Сума має бути більшою за нуль.");
        }
        try {
            amount = amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Суму можна вказати з точністю до копійки.", ex);
        }
    }

    public BigDecimal signedAmount() {
        return type == Type.INCOME ? amount : amount.negate();
    }
}
