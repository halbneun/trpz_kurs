package ua.accounting.accounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class ExchangeLines {
  final JdbcTemplate db;
  final Ledger ledger;

  public ExchangeLines(JdbcTemplate db, Ledger ledger) {
    this.db = db;
    this.ledger = ledger;
  }

  record Line(
      UUID id, String account, LocalDate day, String kind, BigDecimal amount, String category) {}

  @GetMapping("/exchange-lines")
  public List<Map<String, Object>> export() {
    return db.queryForList(
        """
        select e.id,a.name account,e.day,e.kind,e.amount,e.category from entries e join accounts a on a.id=e.account_id
        where e.status='POSTED' and not exists(select 1 from transfer_entries t where t.entry_id=e.id) order by e.day,e.id
        """);
  }

  @PostMapping("/exchange-lines")
  @Transactional
  public void ingest(@RequestBody List<Line> rows) {
    for (var row : rows) {
      String name = Ledger.label(row.account());
      db.update("insert into accounts(name) values (?) on conflict do nothing", name);
      Long account = db.queryForObject("select id from accounts where name=? and owner_id=current_setting('finance.uid')::bigint", Long.class, name);
      ledger.post(
          new Ledger.Entry(row.id(), account, row.day(), row.kind(), row.amount(), row.category()));
    }
  }
}
