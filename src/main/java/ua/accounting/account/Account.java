package ua.accounting.account;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class Account {
    private final List<Transaction> history = new ArrayList<>();

    public void record(Transaction transaction) {
        history.add(Objects.requireNonNull(transaction));
    }

    public List<Transaction> history() {
        return List.copyOf(history);
    }

    public BigDecimal getBalance() {
        BigDecimal balance = BigDecimal.ZERO.setScale(2);
        for (Transaction transaction : history) {
            balance = balance.add(transaction.signedAmount());
        }
        return balance;
    }
}
