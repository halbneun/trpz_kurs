package ua.accounting.accounts;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class Operations {
  enum State {
    PLANNED {
      boolean allows(State next) {
        return next == POSTED || next == CANCELLED;
      }
    },
    POSTED {
      boolean allows(State next) {
        return next == CANCELLED;
      }
    },
    CANCELLED {
      boolean allows(State next) {
        return false;
      }
    };

    abstract boolean allows(State next);
  }

  record Draft(Ledger.Entry entry, String description, String tags) {}

  record Update(State state) {}

  record Copy(LocalDate day) {}

  private final JdbcTemplate db;

  final ExchangeRates rates;

  public Operations(JdbcTemplate db, ExchangeRates rates) {
    this.rates = rates;
    this.db = db;
  }

  @PostMapping("/operations")
  public void create(@RequestBody Draft draft) {
    var e = Ledger.validate(draft.entry());
    db.update(
        "insert into entries(id,account_id,day,kind,amount,category,status,description,tags)"
            + " values(?,?,?,?,?,?,'PLANNED',?,?)",
        e.id(),
        e.accountId(),
        e.day(),
        e.kind(),
        e.amount(),
        e.category(),
        Objects.toString(draft.description(), ""),
        Objects.toString(draft.tags(), ""));
  }

  @PutMapping("/operations/{id}")
  public void edit(@PathVariable UUID id, @RequestBody Draft draft) {
    var e = Ledger.validate(draft.entry());
    if (!id.equals(e.id())) throw Ledger.bad("Ідентифікатори запису не збігаються");
    int count =
        db.update(
            "update entries set day=?,kind=?,amount=?,category=?,description=?,tags=? where id=?"
                + " and account_id=? and status='PLANNED'",
            e.day(),
            e.kind(),
            e.amount(),
            e.category(),
            Objects.toString(draft.description(), ""),
            Objects.toString(draft.tags(), ""),
            id,
            e.accountId());
    if (count != 1)
      throw Ledger.bad("Редагування дозволено для запланованого запису активного рахунку");
  }

  @Transactional
  @PostMapping("/operations/{id}/copy")
  public UUID copy(@PathVariable UUID id, @RequestBody Copy to) {
    if (to.day() == null) throw Ledger.bad("Вкажіть нову дату");
    UUID newId = UUID.randomUUID();
    int n =
        db.update(
            """
            insert into entries(id,account_id,day,kind,amount,category,status,description,tags)
            select ?,account_id,?,kind,amount,category,'PLANNED',description,tags from entries where id=?
            and not exists(select 1 from transfer_entries where entry_id=entries.id)
            """,
            newId,
            to.day(),
            id);
    if (n == 0) throw Ledger.bad("Оберіть дохід або витрату");
    db.update(
        "insert into entry_parts(entry_id,part_no,item,category,amount) select"
            + " ?,part_no,item,category,amount from entry_parts where entry_id=?",
        newId,
        id);
    return newId;
  }

  @Transactional
  @PostMapping("/operations/{id}/state")
  public void change(@PathVariable UUID id, @RequestBody Update update) {
    var states =
        db.queryForList(
            """
            select status from entries where id=? and not exists(select 1 from transfer_entries where entry_id=entries.id) for update
            """,
            String.class,
            id);
    if (states.isEmpty() || !State.valueOf(states.getFirst()).allows(update.state()))
      throw Ledger.bad("Недоступний перехід статусу");
    if (update.state() == State.POSTED) {
      if (Boolean.TRUE.equals(
          db.queryForObject(
              "select exists(select 1 from entries e join entry_parts p on p.entry_id=e.id where"
                  + " e.id=? group by e.id,e.amount,e.kind having sum(p.amount)<>e.amount or"
                  + " e.kind<>'EXPENSE')",
              Boolean.class,
              id))) throw Ledger.bad("Виправте розподіл перед проведенням");
      var rate =
          db.queryForObject(
              "select a.currency,e.day from entries e join accounts a on a.id=e.account_id where"
                  + " e.id=?",
              (r, i) -> Map.entry(r.getString(1), r.getObject(2, LocalDate.class)),
              id);
      db.update(
          "update entries set fx_rate=?,status=? where id=?",
          rates.rate(rate.getKey(), rate.getValue()),
          update.state().name(),
          id);
    } else db.update("update entries set status=? where id=?", update.state().name(), id);
  }

  @GetMapping("/operations/{id}/events")
  public List<Map<String, Object>> events(@PathVariable UUID id) {
    return db.queryForList("select * from entry_events where entry_id=? order by seq", id);
  }

  @GetMapping("/operations")
  public List<Map<String, Object>> all(
      @RequestParam(required = false) Long accountId,
      @RequestParam(defaultValue = "") String search,
      @RequestParam(required = false) LocalDate start,
      @RequestParam(required = false) LocalDate end,
      @RequestParam(required = false) java.math.BigDecimal minimum,
      @RequestParam(required = false) java.math.BigDecimal maximum,
      @RequestParam(required = false) Long participant) {
    StringBuilder sql =
        new StringBuilder(
            "select e.* from entries e join accounts a on a.id=e.account_id where position(lower(?)"
                + " in lower(category||' '||description||' '||tags))>0");
    List<Object> args = new ArrayList<>();
    args.add(search);
    Object[][] filters = {
      {"e.account_id=?", accountId},
      {"e.day>=?", start},
      {"e.day<=?", end},
      {"e.amount>=?", minimum},
      {"e.amount<=?", maximum},
      {"a.owner_id=?", participant}
    };
    for (var filter : filters)
      if (filter[1] != null) {
        sql.append(" and ").append(filter[0]);
        args.add(filter[1]);
      }
    return db.queryForList(sql.append(" order by e.day desc,e.id").toString(), args.toArray());
  }
}
