package ua.accounting;

import java.io.Console;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Scanner;
import ua.accounting.account.Account;
import ua.accounting.account.Transaction;

public class Main {
    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Scanner input;

    private Main(Scanner input) {
        this.input = input;
    }

    public static void main(String[] args) {
        Console console = System.console();
        try (Scanner input = console == null ? new Scanner(System.in) : new Scanner(console.reader())) {
            new Main(input).run();
        }
    }

    private void run() {
        while (true) {
            try {
                switch (read("1 — створити рахунок, 2 — дохід, 3 — витрата, 4 — історія, 0 — вихід")) {
                    case "1" -> createAccount();
                    case "2" -> record(Transaction.Type.INCOME);
                    case "3" -> record(Transaction.Type.EXPENSE);
                    case "4" -> showHistory();
                    case "0" -> { return; }
                    default -> System.out.println("Оберіть пункт від 0 до 4.");
                }
            } catch (NoSuchElementException ex) {
                return;
            } catch (IllegalArgumentException ex) {
                System.out.println(ex.getMessage());
            }
        }
    }

    private void createAccount() {
        String name = read("Назва нового рахунку:");
        if (name.isBlank()) {
            throw new IllegalArgumentException("Вкажіть назву рахунку.");
        }
        if (accounts.putIfAbsent(name, new Account()) != null) {
            throw new IllegalArgumentException("Рахунок з такою назвою вже існує.");
        }
        System.out.println("Рахунок створено.");
    }

    private Account chooseAccount() {
        if (accounts.isEmpty()) {
            throw new IllegalArgumentException("Спочатку створіть рахунок.");
        }
        System.out.println("Рахунки: " + String.join(", ", accounts.keySet()));
        Account account = accounts.get(read("Введіть назву рахунку:"));
        if (account == null) {
            throw new IllegalArgumentException("Рахунок не знайдено.");
        }
        return account;
    }

    private void record(Transaction.Type type) {
        Account account = chooseAccount();
        LocalDate date;
        BigDecimal amount;
        try {
            date = LocalDate.parse(read("Дата (РРРР-ММ-ДД):"));
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Перевірте дату і формат РРРР-ММ-ДД.", ex);
        }
        try {
            amount = new BigDecimal(read("Сума у гривнях:").replace(',', '.'));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Вкажіть числову суму.", ex);
        }
        account.record(new Transaction(date, type, amount, read("Категорія:")));
        showBalance(account);
    }

    private void showHistory() {
        Account account = chooseAccount();
        if (account.history().isEmpty()) {
            System.out.println("Операцій ще немає.");
        }
        for (Transaction row : account.history()) {
            System.out.printf("%s  %s  %s грн%n", row.date(), row.category(), row.signedAmount());
        }
        showBalance(account);
    }

    private void showBalance(Account account) {
        System.out.println("Залишок: " + account.getBalance() + " грн");
    }

    private String read(String prompt) {
        System.out.println(prompt);
        return input.nextLine().strip();
    }
}
