package ua.accounting.accounts;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@EnableScheduling
public class Planning {
  private final JdbcTemplate db;
  private final Ledger ledger;

  public Planning(JdbcTemplate db, Ledger ledger) {
    this.db = db;
    this.ledger = ledger;
  }

  enum State {
    ACTIVE {
      void requireActive() {}
    },
    CANCELLED {
      void requireActive() {
        throw Ledger.bad("Правило вже скасовано");
      }
    };

    abstract void requireActive();
  }

  record Template(
      UUID id, long account, LocalDate day, String kind, BigDecimal amount, String category) {
    Ledger.Entry copyFor(LocalDate date) {
      UUID occurrence = UUID.nameUUIDFromBytes((id + ":" + date).getBytes(StandardCharsets.UTF_8));
      return new Ledger.Entry(occurrence, account, date, kind, amount, category);
    }
  }

  @PostMapping("/plans")
  public void create(@RequestBody Ledger.Entry input) {
    var e = Ledger.validate(input);
    db.update(
        "insert into plans(id,account_id,first_day,next_day,amount,kind,category)"
            + " values(?,?,?,?,?,?,?)",
        e.id(),
        e.accountId(),
        e.day(),
        e.day(),
        e.amount(),
        e.kind(),
        e.category());
  }

  @GetMapping("/plans")
  public List<Map<String, Object>> plans() {
    return db.queryForList("select * from plans order by next_day,id");
  }

  @PostMapping("/plans/{id}/cancel")
  @Transactional
  public void cancel(@PathVariable UUID id) {
    var states = db.queryForList("select state from plans where id=? for update", String.class, id);
    if (states.isEmpty()) throw Ledger.bad("Правило не знайдено");
    State.valueOf(states.getFirst()).requireActive();
    db.update("update plans set state='CANCELLED' where id=?", id);
  }

  @Scheduled(fixedDelay = 60000)
  @PostMapping("/plans/process")
  @Transactional
  public void process() {
    var due =
        db.query(
            "select * from plans where state='ACTIVE' and next_day<=? order by id for update skip"
                + " locked",
            (r, i) ->
                new Template(
                    r.getObject("id", UUID.class),
                    r.getLong("account_id"),
                    r.getObject("first_day", LocalDate.class),
                    r.getString("kind"),
                    r.getBigDecimal("amount"),
                    r.getString("category")),
            LocalDate.now());
    for (var rule : due) {
      LocalDate next =
          db.queryForObject("select next_day from plans where id=?", LocalDate.class, rule.id());
      while (!next.isAfter(LocalDate.now())) {
        ledger.post(rule.copyFor(next));
        YearMonth month = YearMonth.from(next).plusMonths(1);
        next = month.atDay(Math.min(rule.day().getDayOfMonth(), month.lengthOfMonth()));
      }
      db.update("update plans set next_day=? where id=?", next, rule.id());
    }
  }

  @PutMapping(
      value = "/receipts/{id}",
      consumes = {"image/jpeg", "image/png"})
  public void attach(
      @PathVariable UUID id,
      @RequestBody byte[] image,
      @RequestHeader("Content-Type") String mime) {
    if (image.length == 0 || image.length > 8 * 1024 * 1024)
      throw Ledger.bad("Допустимий розмір зображення — до 8 МБ");
    int changed =
        db.update(
            """
            insert into receipts(entry_id,image,mime) select id,?,? from entries where id=? and kind='EXPENSE'
            on conflict(entry_id) do update set image=excluded.image,mime=excluded.mime,original_pdf=null
            """,
            image,
            mime,
            id);
    if (changed == 0) throw Ledger.bad("Оберіть витрату");
  }

  @GetMapping("/receipts/{id}")
  public ResponseEntity<byte[]> receipt(@PathVariable UUID id) {
    return db.query(
        "select image,mime from receipts where entry_id=?",
        rs -> {
          if (!rs.next()) return ResponseEntity.notFound().<byte[]>build();
          return ResponseEntity.ok().header("Content-Type", rs.getString(2)).body(rs.getBytes(1));
        },
        id);
  }
}
