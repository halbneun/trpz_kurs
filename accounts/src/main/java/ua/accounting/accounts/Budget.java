package ua.accounting.accounts;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class Budget {
  record Limit(LocalDate month, String category, BigDecimal planned) {}

  final JdbcTemplate db;
  final Family family;

  public Budget(JdbcTemplate db, Family family) {
    this.db = db;
    this.family = family;
  }

  @PostMapping("/budget")
  public void save(@RequestBody Limit input) {
    if (input.month() == null) throw Ledger.bad("Вкажіть місяць");
    db.update(
        "insert into budgets(month,category,planned) values(?,?,?) on"
            + " conflict(household_id,month,category) do update set planned=excluded.planned",
        input.month().withDayOfMonth(1),
        Ledger.label(input.category()),
        Ledger.money(input.planned()));
  }

  @GetMapping("/budget")
  public List<Map<String, Object>> month(@RequestParam LocalDate day) {
    LocalDate month = day.withDayOfMonth(1);
    var actual = new HashMap<String, BigDecimal>();
    for (var row : family.statistics(month, month.plusMonths(1).minusDays(1), null, ""))
      if ("EXPENSE".equals(row.get("kind")))
        actual.put((String) row.get("category"), (BigDecimal) row.get("amount"));
    var limits =
        db.queryForList(
            "select category,planned from budgets where month=? order by category", month);
    for (var row : limits) {
      BigDecimal spent = actual.getOrDefault((String) row.get("category"), BigDecimal.ZERO);
      row.put("actual", spent);
      row.put("remaining", ((BigDecimal) row.get("planned")).subtract(spent));
    }
    return limits;
  }

  @GetMapping("/upcoming")
  public List<Map<String, Object>> upcoming() {
    return db.queryForList(
        """
        select e.day,e.category,e.amount,a.currency from entries e join accounts a on a.id=e.account_id
        where e.status='PLANNED' and e.kind='EXPENSE' and e.day between current_date and current_date+7
        union all select p.next_day,p.category,p.amount,a.currency from plans p join accounts a on a.id=p.account_id
        where p.state='ACTIVE' and p.kind='EXPENSE' and p.next_day between current_date and current_date+7 order by day
        """);
  }
}
