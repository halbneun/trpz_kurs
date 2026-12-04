package ua.accounting.accounts;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class Categories {
  private final JdbcTemplate db;

  public Categories(JdbcTemplate db) {
    this.db = db;
  }

  record Category(String name, Long parent) {}

  record Part(String item, String category, BigDecimal amount) {}

  @GetMapping("/categories")
  public List<Map<String, Object>> all() {
    return db.queryForList(
        """
        with recursive tree as (
          select id,name::text as path from categories where parent is null
          union all select c.id,t.path||' / '||c.name from categories c join tree t on c.parent=t.id
        ) select * from tree order by path
        """);
  }

  @PostMapping("/categories")
  public void create(@RequestBody Category c) {
    if (c.parent() != null
        && db.queryForList("select id from categories where id=?", Long.class, c.parent())
            .isEmpty()) throw Ledger.bad("Батьківська категорія недоступна");
    db.update(
        "insert into categories(name,parent) values(?,?)", Ledger.label(c.name()), c.parent());
  }

  @GetMapping("/parts/{id}")
  public List<Part> parts(@PathVariable UUID id) {
    return db.query(
        "select item,category,amount from entry_parts where entry_id=? order by part_no",
        (r, i) -> new Part(r.getString(1), r.getString(2), r.getBigDecimal(3)),
        id);
  }

  @GetMapping("/suggest-category")
  public Map<String, String> suggest(@RequestParam String item) {
    var match =
        db.queryForList(
            """
            select p.category from entry_parts p join entries e on e.id=p.entry_id join accounts a on a.id=e.account_id
            where a.owner_id=nullif(current_setting('finance.uid',true),'')::bigint and lower(p.item)=lower(?) and e.status='POSTED'
            group by p.category order by count(*) desc,max(e.day) desc,p.category limit 1
            """,
            String.class,
            item.strip());
    return Map.of("category", match.isEmpty() ? "" : match.getFirst());
  }

  @Transactional
  @PostMapping("/parts/{id}")
  public void allocate(@PathVariable UUID id, @RequestBody List<Part> input) {
    if (input.isEmpty() || input.size() > 500 || input.stream().anyMatch(Objects::isNull)) throw Ledger.bad("Вкажіть від 1 до 500 позицій");
    var total =
        db.queryForList(
            "select amount from entries where id=? and kind='EXPENSE' and status in"
                + " ('PLANNED','POSTED') and not exists(select 1 from transfer_entries where"
                + " entry_id=entries.id) for update",
            BigDecimal.class,
            id);
    if (total.isEmpty()) throw Ledger.bad("Оберіть доступну заплановану або проведену витрату");
    List<Part> valid =
        input.stream()
            .map(
                p ->
                    new Part(
                        Ledger.label(p.item()),
                        Ledger.label(p.category()),
                        Ledger.money(p.amount())))
            .toList();
    if (valid.stream()
            .map(Part::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add)
            .compareTo(total.getFirst())
        != 0) throw Ledger.bad("Сума позицій має збігатися з витратою");
    var old = parts(id);
    if (old.equals(valid)) return;
    if (!old.isEmpty()
        && !Boolean.TRUE.equals(
            db.queryForObject(
                "select status='PLANNED' from entries where id=?", Boolean.class, id)))
      throw Ledger.bad("Для зміни розподілу скасуйте запис і створіть новий");
    if (!old.isEmpty()) db.update("delete from entry_parts where entry_id=?", id);
    int n = 0;
    for (Part part : valid)
      db.update(
          "insert into entry_parts values(?,?,?,?,?)",
          id,
          ++n,
          part.item(),
          part.category(),
          part.amount());
  }
}
