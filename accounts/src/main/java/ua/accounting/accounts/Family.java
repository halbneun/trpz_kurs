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

  record Goal(String name, BigDecimal target, LocalDate deadline) {}

  record Spend(UUID id, long goal, LocalDate day, String category, BigDecimal amount) {}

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
      @RequestParam LocalDate start,
      @RequestParam LocalDate end,
      @RequestParam(required = false) Long accountId,
      @RequestParam(defaultValue = "") String category) {
    return db.queryForList(
        """
        select kind,category,round(sum(amount),2) amount from (
            select e.kind,coalesce(p.category,e.category) category,coalesce(p.amount,e.amount)*e.fx_rate amount
            from entries e left join entry_parts p on p.entry_id=e.id where e.status='POSTED' and e.day between ? and ?
            and (cast(? as bigint) is null or e.account_id=?) and not exists(select 1 from transfer_entries t where t.entry_id=e.id)
            union all select 'EXPENSE',category,amount from fund_spending where day between ? and ? and cast(? as bigint) is null
        ) items where (?='' or items.category=?) group by kind,category order by kind,category
        """,
        start,
        end,
        accountId,
        accountId,
        start,
        end,
        accountId,
        category,
        category);
  }

  @PostMapping("/goals")
  public void goal(@RequestBody Goal g) {
    db.update(
        "insert into goals(name,target,deadline) values(?,?,?)",
        Ledger.label(g.name()),
        Ledger.money(g.target()),
        g.deadline());
  }

  @Transactional
  @PostMapping("/fund-spending")
  public void spend(@RequestBody Spend s) {
    var amount = Ledger.money(s.amount());
    if (s.day() == null || s.id() == null) throw Ledger.bad("Перевірте дату витрати");
    if (db.queryForList("select id from goals where id=? for update", Long.class, s.goal())
        .isEmpty()) throw Ledger.bad("Ціль не знайдено");
    BigDecimal saved =
        db.queryForObject(
            """
            select coalesce((select sum(amount) from contributions where goal_id=?),0)
                 - coalesce((select sum(amount) from fund_spending where goal_id=?),0)
            """,
            BigDecimal.class,
            s.goal(),
            s.goal());
    if (saved.compareTo(amount) < 0) throw Ledger.bad("Недостатньо коштів у цілі");
    db.update(
        "insert into fund_spending values(?,?,?,?,?)",
        s.id(),
        s.goal(),
        s.day(),
        Ledger.label(s.category()),
        amount);
  }

  @Transactional
  @PostMapping("/contributions")
  public void contribute(@RequestBody Contribution c) {
    if (c.id() == null) throw Ledger.bad("Потрібен ідентифікатор внеску");
    BigDecimal amount = Ledger.money(c.amount());
    if (db.queryForList("select id from contributions where id=?", UUID.class, c.id()).isEmpty()
        && balance(c.account()).compareTo(amount) < 0)
      throw Ledger.bad("Недостатньо коштів на рахунку для внеску");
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

  BigDecimal balance(long account) {
    return db.queryForObject(
        "select coalesce(sum(case kind when 'INCOME' then amount else -amount end),0) from entries"
            + " where account_id=? and status='POSTED'",
        BigDecimal.class,
        account);
  }

  @GetMapping("/contributions/{id}")
  public List<Map<String, Object>> details(@PathVariable long id) {
    return db.queryForList(
        "select c.id,c.amount,c.booked_day,c.account_id,c.user_id from contributions c where"
            + " c.goal_id=? order by c.booked_day,c.id",
        id);
  }

  @GetMapping("/capital")
  public Map<String, Object> capital(@RequestParam LocalDate day) {
    var rows =
        db.queryForList(
            """
            select a.name,a.kind,a.currency,coalesce(sum(case when e.kind='INCOME' then e.amount else -e.amount end),0) balance
            from accounts a left join entries e on e.account_id=a.id and e.status='POSTED' and e.day<=?
            group by a.id order by a.id
            """,
            day);
    BigDecimal sum = BigDecimal.ZERO;
    for (var row : rows) {
      BigDecimal balance = (BigDecimal) row.get("balance");
      var converted =
          balance.signum() == 0
              ? BigDecimal.ZERO
              : ExchangeRates.currency((String) row.get("currency"))
                  .toUah(balance, rates.rate((String) row.get("currency"), day));
      if ("Кредит".equals(row.get("kind"))) converted = converted.abs().negate();
      row.put("uah", converted);
      sum = sum.add(converted);
    }
    var fund =
        db.queryForObject(
            "select coalesce((select sum(amount) from contributions where"
                + " booked_day<=?),0)-coalesce((select sum(amount) from fund_spending where"
                + " day<=?),0)",
            BigDecimal.class,
            day,
            day);
    return Map.of("rows", rows, "fund", fund, "total", sum.add(fund));
  }

  @GetMapping("/balance-history")
  public List<Map<String, Object>> balanceHistory(
      @RequestParam long accountId, @RequestParam LocalDate start, @RequestParam LocalDate end) {
    return db.queryForList(
        """
        select * from (select day,sum(sum(case kind when 'INCOME' then amount else -amount end)) over(order by day) balance
        from entries where account_id=? and status='POSTED' and day<=? group by day) series where day>=? order by day
        """,
        accountId,
        end,
        start);
  }

  @GetMapping("/goals")
  public List<Map<String, Object>> goals() {
    return db.queryForList(
        """
        select g.id,g.name,g.target,g.deadline,coalesce(sum(c.amount),0)-coalesce((select sum(s.amount) from fund_spending s where s.goal_id=g.id),0) saved from goals g
        left join contributions c on c.goal_id=g.id group by g.id order by g.id
        """);
  }
}
