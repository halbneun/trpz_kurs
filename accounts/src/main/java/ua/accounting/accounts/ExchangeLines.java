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

  private final ExchangeRates rates;

  public ExchangeLines(JdbcTemplate db, Ledger ledger, ExchangeRates rates) {
    this.rates = rates;
    this.db = db;
    this.ledger = ledger;
  }

  record Line(
      UUID id,
      String account,
      LocalDate day,
      String kind,
      BigDecimal amount,
      String category,
      String currency) {}

  @GetMapping("/exchange-lines")
  public List<Map<String, Object>> export() {
    return db.queryForList(
        """
        select e.id,a.name account,a.currency,e.day,e.kind,e.amount,e.category from entries e join accounts a on a.id=e.account_id
        where e.status='POSTED' and not exists(select 1 from transfer_entries t where t.entry_id=e.id) order by e.day,e.id
        """);
  }

  @PostMapping("/exchange-lines")
  @Transactional
  public void ingest(@RequestBody List<Line> rows) {
    for (var row : rows) {
      String name = Ledger.label(row.account());
      String code = ExchangeRates.currency(row.currency()).code();
      if (Boolean.TRUE.equals(
          db.queryForObject(
              """
              select exists(select 1 from entries e join accounts a on a.id=e.account_id
              where e.id=? and a.name=? and a.currency=? and e.day=? and e.kind=? and e.amount=? and e.category=? and e.status='POSTED')
              """,
              Boolean.class,
              row.id(),
              name,
              code,
              row.day(),
              row.kind(),
              row.amount(),
              row.category()))) continue;
      db.update(
          "insert into accounts(name,currency) values (?,?) on conflict do nothing", name, code);
      Long account =
          db.queryForObject(
              "select id from accounts where name=? and"
                  + " owner_id=nullif(current_setting('finance.uid',true),'')::bigint",
              Long.class,
              name);
      if (!rates.account(account).equals(code))
        throw Ledger.bad("Валюта рахунку відрізняється від валюти файла");
      ledger.post(
          new Ledger.Entry(row.id(), account, row.day(), row.kind(), row.amount(), row.category()));
    }
  }
}
