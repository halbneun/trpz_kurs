package ua.accounting.accounts;

import java.math.*;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class Contracts {
  record Contract(
      long account,
      String name,
      String kind,
      BigDecimal principal,
      BigDecimal rate,
      LocalDate start,
      int months,
      boolean capitalized,
      String repayment,
      Integer intervalMonths) {
    Contract(
        long account,
        String name,
        String kind,
        BigDecimal principal,
        BigDecimal rate,
        LocalDate start,
        int months,
        boolean capitalized,
        String repayment) {
      this(account, name, kind, principal, rate, start, months, capitalized, repayment, 1);
    }

    int interval() {
      return intervalMonths == null || "LOAN".equals(kind) ? 1 : intervalMonths;
    }
  }

  record Accrual(LocalDate due, BigDecimal actual) {}

  record Period(
      LocalDate due,
      BigDecimal principal,
      BigDecimal principalPayment,
      BigDecimal expected,
      BigDecimal actual,
      BigDecimal difference) {}

  final JdbcTemplate db;

  public Contracts(JdbcTemplate db) {
    this.db = db;
  }

  @PostMapping("/contracts")
  public void create(@RequestBody Contract c) {
    if (!("DEPOSIT".equals(c.kind()) || "LOAN".equals(c.kind()))
        || c.start() == null
        || c.rate() == null
        || c.rate().signum() < 0
        || c.rate().compareTo(new BigDecimal("1000")) > 0
        || c.rate().stripTrailingZeros().scale() > 5
        || c.months() < 1
        || c.months() > 600)
      throw Ledger.bad("Перевірте тип, ставку та строк договору (1–600 місяців)");
    if (!List.of(1, 3, 6, 12).contains(c.interval()))
      throw Ledger.bad("Перевірте інтервал нарахування");
    String repayment = c.repayment() == null ? "DIFFERENTIATED" : c.repayment();
    if (!List.of("ANNUITY", "DIFFERENTIATED").contains(repayment))
      throw Ledger.bad("Перевірте графік погашення");
    db.update(
        "insert into"
            + " contracts(account_id,name,kind,principal,rate,start_day,months,capitalized,repayment,interval_months)"
            + " values(?,?,?,?,?,?,?,?,?,?)",
        c.account(),
        Ledger.label(c.name()),
        c.kind(),
        Ledger.money(c.principal()),
        c.rate(),
        c.start(),
        c.months(),
        c.capitalized(),
        repayment,
        c.interval());
  }

  @GetMapping("/contracts")
  public List<Map<String, Object>> contracts(@RequestParam long accountId) {
    return db.queryForList("select * from contracts where account_id=? order by id", accountId);
  }

  @GetMapping("/contracts/{id}/schedule")
  public List<Period> schedule(@PathVariable long id) {
    var contracts =
        db.query(
            "select * from contracts where id=?",
            (r, i) ->
                new Contract(
                    r.getLong("account_id"),
                    r.getString("name"),
                    r.getString("kind"),
                    r.getBigDecimal("principal"),
                    r.getBigDecimal("rate"),
                    r.getObject("start_day", LocalDate.class),
                    r.getInt("months"),
                    r.getBoolean("capitalized"),
                    r.getString("repayment"),
                    r.getInt("interval_months")),
            id);
    if (contracts.isEmpty()) throw Ledger.bad("Договір не знайдено");
    Map<LocalDate, BigDecimal> actual = new HashMap<>();
    db.query(
        "select due,actual from accruals where contract_id=?",
        r -> {
          actual.put(r.getObject(1, LocalDate.class), r.getBigDecimal(2));
        },
        id);
    return calculate(contracts.getFirst(), actual);
  }

  static List<Period> calculate(Contract c, Map<LocalDate, BigDecimal> actual) {
    var result = new ArrayList<Period>();
    BigDecimal principal = c.principal();
    LocalDate from = c.start();
    boolean loan = "LOAN".equals(c.kind());
    MathContext precision = MathContext.DECIMAL128;
    BigDecimal monthly = c.rate().divide(BigDecimal.valueOf(1200), precision);
    BigDecimal fixedPrincipal =
        c.principal().divide(BigDecimal.valueOf(c.months()), 2, RoundingMode.HALF_UP);
    BigDecimal payment = fixedPrincipal;
    if (loan && monthly.signum() > 0 && "ANNUITY".equals(c.repayment())) {
      BigDecimal factor = BigDecimal.ONE.add(monthly).pow(c.months(), precision);
      payment =
          c.principal()
              .multiply(monthly)
              .multiply(factor)
              .divide(factor.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);
    }
    for (int offset = 0; offset < c.months(); offset += c.interval()) {
      int i = Math.min(c.months(), offset + c.interval());
      LocalDate to = c.start().plusMonths(i);
      BigDecimal expected =
          principal
              .multiply(c.rate())
              .multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(from, to)))
              .divide(BigDecimal.valueOf(36500), 2, RoundingMode.HALF_UP);
      BigDecimal observed = actual.get(to);
      if (loan) expected = principal.multiply(monthly).setScale(2, RoundingMode.HALF_UP);
      BigDecimal repayment = BigDecimal.ZERO;
      if (loan)
        repayment = "ANNUITY".equals(c.repayment()) ? payment.subtract(expected) : fixedPrincipal;
      if (i == c.months()) repayment = principal;
      repayment = repayment.max(BigDecimal.ZERO).min(principal);
      result.add(
          new Period(
              to,
              principal,
              repayment,
              expected,
              observed,
              observed == null ? null : observed.subtract(expected)));
      if (loan) principal = principal.subtract(repayment);
      else if (c.capitalized()) principal = principal.add(expected);
      from = to;
    }
    return result;
  }

  @PostMapping("/contracts/{id}/accruals")
  public void record(@PathVariable long id, @RequestBody Accrual a) {
    if (a.actual() == null
        || a.actual().signum() < 0
        || a.actual().stripTrailingZeros().scale() > 2
        || schedule(id).stream().noneMatch(p -> p.due().equals(a.due())))
      throw Ledger.bad("Перевірте дату і суму нарахування");
    db.update(
        "insert into accruals values(?,?,?) on conflict(contract_id,due) do update set"
            + " actual=excluded.actual",
        id,
        a.due(),
        a.actual());
  }
}
