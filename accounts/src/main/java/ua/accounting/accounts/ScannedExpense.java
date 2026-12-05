package ua.accounting.accounts;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class ScannedExpense {
  final Ledger ledger;
  final Categories categories;
  final Planning planning;
  final org.springframework.jdbc.core.JdbcTemplate db;

  @GetMapping("/original/{id}")
  public org.springframework.http.ResponseEntity<byte[]> original(@PathVariable java.util.UUID id) {
    return db.query(
        "select coalesce(original_pdf,image),case when original_pdf is null then mime else"
            + " 'application/pdf' end from receipts where entry_id=?",
        rs -> {
          if (!rs.next()) return org.springframework.http.ResponseEntity.notFound().<byte[]>build();
          return org.springframework.http.ResponseEntity.ok()
              .header("Content-Type", rs.getString(2))
              .body(rs.getBytes(1));
        },
        id);
  }

  public ScannedExpense(
      Ledger ledger,
      Planning planning,
      org.springframework.jdbc.core.JdbcTemplate db,
      Categories categories) {
    this.db = db;
    this.categories = categories;
    this.ledger = ledger;
    this.planning = planning;
  }

  record Scan(
      Ledger.Entry entry,
      byte[] image,
      String mime,
      byte[] pdf,
      java.util.List<Categories.Part> parts,
      String merchant) {}

  @Transactional
  @PostMapping("/scanned-expense")
  public void save(@RequestBody Scan scan) {
    if (scan.entry() == null || !"EXPENSE".equals(scan.entry().kind()))
      throw Ledger.bad("Оберіть операцію витрати");
    if (scan.image() == null
        || !("image/png".equals(scan.mime()) || "image/jpeg".equals(scan.mime())))
      throw Ledger.bad("Перевірте формат скана");
    ledger.post(scan.entry());
    String status =
        db.queryForObject(
            "select status from entries where id=? for update", String.class, scan.entry().id());
    if (!"POSTED".equals(status)) throw Ledger.bad("Оберіть проведену витрату");
    planning.attach(scan.entry().id(), scan.image(), scan.mime());
    if (scan.parts() != null && !scan.parts().isEmpty())
      categories.allocate(scan.entry().id(), scan.parts());
    if (scan.merchant() != null && !scan.merchant().isBlank())
      db.update(
          "update entries set description=? where id=?",
          Ledger.label(scan.merchant()),
          scan.entry().id());
    if (scan.pdf() != null) {
      if (scan.pdf().length > 8 * 1024 * 1024) throw Ledger.bad("PDF перевищує 8 МБ");
      db.update(
          "update receipts set original_pdf=? where entry_id=?", scan.pdf(), scan.entry().id());
    }
  }
}
