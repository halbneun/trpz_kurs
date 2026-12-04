package ua.accounting.accounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class Family {
  private final JdbcTemplate db;
  private final Ledger ledger;

  private final ExchangeRates rates;

  public Family(JdbcTemplate db, Ledger ledger, ExchangeRates rates) {
    this.rates = rates;
    this.db = db;
    this.ledger = ledger;
  }

  record Transfer(
      long source, long destination, LocalDate day, BigDecimal amount, BigDecimal received) {}

  record Goal(String name, BigDecimal target) {}

  record Contribution(UUID id, long account, long goal, BigDecimal amount) {}

  @Transactional
  @PostMapping("/transfers")
  public void transfer(@RequestBody Transfer t) {
    if (t.source() == t.destination()) throw Ledger.bad("Виберіть два різні рахунки");
    boolean same = rates.account(t.source()).equals(rates.account(t.destination()));
    BigDecimal creditAmount = same ? t.amount() : Ledger.money(t.received());
    UUID debit = UUID.randomUUID(), credit = UUID.randomUUID();
    ledger.post(new Ledger.Entry(debit, t.source(), t.day(), "EXPENSE", t.amount(), "Переказ"));
    ledger.post(
        new Ledger.Entry(credit, t.destination(), t.day(), "INCOME", creditAmount, "Переказ"));
    db.update("insert into transfer_entries values(?),(?)", debit, credit);
  }

  @GetMapping("/statistics-data")
  public List<Map<String, Object>> statistics(
      @RequestParam LocalDate start, @RequestParam LocalDate end) {
    return db.queryForList(
        """
        select e.kind, coalesce(p.category,e.category) category, round(sum(coalesce(p.amount,e.amount)*e.fx_rate),2) amount
        from entries e left join entry_parts p on p.entry_id=e.id
        where e.status='POSTED' and e.day between ? and ?
          and not exists(select 1 from transfer_entries t where t.entry_id=e.id)
        group by e.kind,coalesce(p.category,e.category) order by 1,2
        """,
        start,
        end);
  }

  @PostMapping("/goals")
  public void goal(@RequestBody Goal g) {
    db.update(
        "insert into goals(name,target) values(?,?)",
        Ledger.label(g.name()),
        Ledger.money(g.target()));
  }

  @Transactional
  @PostMapping("/contributions")
  public void contribute(@RequestBody Contribution c) {
    if (c.id() == null) throw Ledger.bad("Потрібен ідентифікатор внеску");
    BigDecimal amount = Ledger.money(c.amount());
    String code = rates.account(c.account());
    ledger.post(
        new Ledger.Entry(
            c.id(), c.account(), LocalDate.now(), "EXPENSE", c.amount(), "Сімейний фонд"));
    int added =
        db.update(
            "insert into contributions(id,account_id,goal_id,amount) values(?,?,?,?) on"
                + " conflict(id) do nothing",
            c.id(),
            c.account(),
            c.goal(),
            ExchangeRates.currency(code).toUah(amount, rates.rate(code, LocalDate.now())));
    if (added == 0) throw Ledger.bad("Внесок уже записано");
    db.update("insert into transfer_entries values(?)", c.id());
  }

  @GetMapping("/goals")
  public List<Map<String, Object>> goals() {
    return db.queryForList(
        """
        select g.id,g.name,g.target,coalesce(sum(c.amount),0) saved from goals g
        left join contributions c on c.goal_id=g.id group by g.id order by g.id
        """);
  }
}
