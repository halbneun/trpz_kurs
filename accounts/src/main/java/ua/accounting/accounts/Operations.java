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

  public Operations(JdbcTemplate db) {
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
    db.update("update entries set status=? where id=?", update.state().name(), id);
  }

  @GetMapping("/operations/{id}/events")
  public List<Map<String, Object>> events(@PathVariable UUID id) {
    return db.queryForList("select * from entry_events where entry_id=? order by seq", id);
  }

  @GetMapping("/operations")
  public List<Map<String, Object>> all(
      @RequestParam long accountId, @RequestParam(defaultValue = "") String search) {
    return db.queryForList(
        """
        select * from entries where account_id=? and position(lower(?) in lower(category||' '||description||' '||tags))>0 order by day desc,id
        """,
        accountId,
        search);
  }
}
