package ua.accounting.accounts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Ledger {
  private final JdbcTemplate db;

  public Ledger(JdbcTemplate db) {
    this.db = db;
  }

  public record Account(String name, boolean shared) {}

  @GetMapping("/health")
  public String health() {
    return "ok";
  }

  @PutMapping("/accounts/{id}/sharing")
  public void sharing(@PathVariable long id, @RequestBody Sharing scope) {
    if (db.update("update accounts set shared=? where id=?", scope.shared(), id) != 1)
      throw bad("Рахунок недоступний для зміни");
  }

  public record Sharing(boolean shared) {}

  public record Entry(
      UUID id, long accountId, LocalDate day, String kind, BigDecimal amount, String category) {}

  static ResponseStatusException bad(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  static String label(String text) {
    if (text == null || text.isBlank() || text.length() > 200)
      throw bad("Вкажіть текст до 200 символів");
    return text.strip();
  }

  static BigDecimal money(BigDecimal amount) {
    if (amount == null || amount.signum() <= 0 || amount.compareTo(BigDecimal.TEN.pow(16)) >= 0)
      throw bad("Недопустима сума");
    try {
      return amount.setScale(2, RoundingMode.UNNECESSARY);
    } catch (ArithmeticException ex) {
      throw bad("Вкажіть суму з точністю до копійки");
    }
  }

  static Entry validate(Entry e) {
    if (e.id() == null
        || e.day() == null
        || !("INCOME".equals(e.kind()) || "EXPENSE".equals(e.kind())))
      throw bad("Перевірте дату, тип та ідентифікатор");
    return new Entry(
        e.id(), e.accountId(), e.day(), e.kind(), money(e.amount()), label(e.category()));
  }

  @PostMapping("/accounts")
  public long create(@RequestBody Account account) {
    Long id =
        db.query(
            "insert into accounts(name,shared) values (?,?) on conflict(owner_id,name) do nothing returning id",
            rs -> rs.next() ? rs.getLong(1) : null,
            label(account.name()), account.shared());
    if (id == null) throw bad("Рахунок із цією назвою вже існує");
    return id;
  }

  @GetMapping("/accounts")
  public List<Map<String, Object>> accounts() {
    return db.queryForList(
        """
        select a.id, a.name, a.shared, coalesce(sum(case e.kind when 'INCOME' then e.amount else -e.amount end),0) balance
        from accounts a left join entries e on e.account_id=a.id and e.status='POSTED' group by a.id order by a.id
        """);
  }

  @GetMapping("/entries")
  public List<Entry> entries(@RequestParam(required = false) Long accountId) {
    String sql =
        "select * from entries where status='POSTED' "
            + (accountId == null ? "" : "and account_id=? ")
            + "order by day,id";
    return db.query(
        sql,
        (rs, i) ->
            new Entry(
                rs.getObject("id", UUID.class),
                rs.getLong("account_id"),
                rs.getObject("day", LocalDate.class),
                rs.getString("kind"),
                rs.getBigDecimal("amount"),
                rs.getString("category")),
        accountId == null ? new Object[] {} : new Object[] {accountId});
  }

  @PostMapping("/entries")
  @Transactional
  public void post(@RequestBody Entry input) {
    Entry e = validate(input);
    try {
      int added =
          db.update(
              "insert into entries(id,account_id,day,kind,amount,category) values(?,?,?,?,?,?) on"
                  + " conflict(id) do nothing",
              e.id(),
              e.accountId(),
              e.day(),
              e.kind(),
              e.amount(),
              e.category());
      if (added == 0
          && !Boolean.TRUE.equals(
              db.queryForObject(
                  "select exists(select 1 from entries where id=? and account_id=? and day=? and"
                      + " kind=? and amount=? and category=?)",
                  Boolean.class,
                  e.id(),
                  e.accountId(),
                  e.day(),
                  e.kind(),
                  e.amount(),
                  e.category()))) throw bad("Конфлікт ідентифікатора операції");
    } catch (DataIntegrityViolationException ex) {
      throw bad("Перевірте рахунок і поля операції");
    }
  }

  @Transactional
  @PostMapping("/batch")
  public void batch(@RequestBody List<Entry> rows) {
    rows.forEach(this::post);
  }
}
