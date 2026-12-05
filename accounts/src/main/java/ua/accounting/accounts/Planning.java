package ua.accounting.accounts;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@EnableScheduling
public class Planning {
  private final JdbcTemplate db;

  private final Ledger ledger;

  private final TransactionTemplate perRule;

  public Planning(JdbcTemplate db, Ledger ledger, PlatformTransactionManager transactions) {
    this.db = db;
    this.ledger = ledger;
    this.perRule = new TransactionTemplate(transactions);
    this.perRule.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
  }

  enum State {
    ACTIVE {
      void requireActive() {}
    },
    FINISHED {
      void requireActive() {
        throw Ledger.bad("Строк дії правила завершився");
      }
    },
    CANCELLED {
      void requireActive() {
        throw Ledger.bad("Правило вже скасовано");
      }
    };

    abstract void requireActive();
  }


  interface Prototype<T> {
    T copy();
  }

  static final class Template implements Prototype<Template> {
    private final UUID rule;
    private final long account;
    private final String kind;
    private final BigDecimal amount;
    private final String category;
    private UUID id;
    private LocalDate day;

    Template(UUID rule, long account, LocalDate day, String kind, BigDecimal amount, String category) {
      this.rule = rule;
      this.id = rule;
      this.account = account;
      this.day = day;
      this.kind = kind;
      this.amount = amount;
      this.category = category;
    }

    private Template(Template source) {
      this.rule = source.rule;
      this.id = source.id;
      this.account = source.account;
      this.day = source.day;
      this.kind = source.kind;
      this.amount = source.amount;
      this.category = source.category;
    }

    @Override
    public Template copy() {
      return new Template(this);
    }

    Template occurrence(LocalDate date) {
      Template clone = copy();
      clone.day = date;
      clone.id = UUID.nameUUIDFromBytes((rule + ":" + date).getBytes(StandardCharsets.UTF_8));
      return clone;
    }

    Ledger.Entry toEntry() {
      return new Ledger.Entry(id, account, day, kind, amount, category);
    }

    Ledger.Entry copyFor(LocalDate date) {
      return occurrence(date).toEntry();
    }

    UUID id() {
      return id;
    }

    UUID rule() {
      return rule;
    }

    long account() {
      return account;
    }

    LocalDate day() {
      return day;
    }

    String kind() {
      return kind;
    }

    BigDecimal amount() {
      return amount;
    }

    String category() {
      return category;
    }
  }

  record RuleInput(
      UUID id,
      long accountId,
      LocalDate day,
      String kind,
      BigDecimal amount,
      String category,
      Frequency frequency,
      LocalDate lastDay) {}

  enum Frequency {
    DAILY,
    WEEKLY,
    MONTHLY;

    LocalDate following(LocalDate next, LocalDate first) {
      return switch (this) {
        case DAILY -> next.plusDays(1);
        case WEEKLY -> next.plusWeeks(1);
        case MONTHLY -> {
          var month = YearMonth.from(next).plusMonths(1);
          yield month.atDay(Math.min(first.getDayOfMonth(), month.lengthOfMonth()));
        }
      };
    }
  }

  record Due(Template template, LocalDate next, LocalDate last, Frequency frequency) {}

  @PostMapping("/plans")
  public void create(@RequestBody RuleInput input) {
    var e =
        Ledger.validate(
            new Ledger.Entry(
                input.id(),
                input.accountId(),
                input.day(),
                input.kind(),
                input.amount(),
                input.category()));
    if (input.lastDay() != null && input.lastDay().isBefore(e.day()))
      throw Ledger.bad("Дата завершення передує початку");
    db.update(
        "insert into"
            + " plans(id,account_id,first_day,next_day,amount,kind,category,frequency,last_day)"
            + " values(?,?,?,?,?,?,?,?,?)",
        e.id(),
        e.accountId(),
        e.day(),
        e.day(),
        e.amount(),
        e.kind(),
        e.category(),
        input.frequency() == null ? "MONTHLY" : input.frequency().name(),
        input.lastDay());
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
  public void scheduled() {
    process();
  }

  @PostMapping("/plans/process")
  public Map<String, Integer> process() {
    LocalDate today = LocalDate.now();
    var ids =
        db.queryForList(
            "select id from plans where state='ACTIVE' and next_day<=? order by id",
            UUID.class,
            today);
    int processed = 0, failed = 0;
    for (UUID id : ids) {
      try {
        if (Boolean.TRUE.equals(perRule.execute(tx -> processRule(id, today)))) processed++;
      } catch (RuntimeException ex) {
        failed++;
        String reason = reason(ex);
        perRule.executeWithoutResult(
            tx -> db.update("update plans set last_error=? where id=?", reason, id));
      }
    }
    return Map.of("processed", processed, "failed", failed);
  }

  static String reason(RuntimeException ex) {
    String text =
        ex instanceof org.springframework.web.server.ResponseStatusException status
                && status.getReason() != null
            ? status.getReason()
            : Objects.toString(ex.getMessage(), ex.getClass().getSimpleName());
    return text.length() > 300 ? text.substring(0, 300) : text;
  }

  boolean processRule(UUID id, LocalDate today) {
    var due =
        db.query(
            "select * from plans where id=? and state='ACTIVE' and next_day<=? for update skip"
                + " locked",
            (r, i) ->
                new Due(
                    new Template(
                        r.getObject("id", UUID.class),
                        r.getLong("account_id"),
                        r.getObject("first_day", LocalDate.class),
                        r.getString("kind"),
                        r.getBigDecimal("amount"),
                        r.getString("category")),
                    r.getObject("next_day", LocalDate.class),
                    r.getObject("last_day", LocalDate.class),
                    Frequency.valueOf(r.getString("frequency"))),
            id,
            today);
    for (var rule : due) {
      LocalDate next = rule.next();
      while (!next.isAfter(today) && (rule.last() == null || !next.isAfter(rule.last()))) {
        ledger.post(rule.template().copyFor(next));
        next = rule.frequency().following(next, rule.template().day());
      }
      boolean finished = rule.last() != null && next.isAfter(rule.last());
      db.update(
          "update plans set next_day=?,state=?,last_error=null where id=?",
          next,
          finished ? "FINISHED" : "ACTIVE",
          rule.template().rule());
    }
    return !due.isEmpty();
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
