package ua.accounting.exchange;

import java.io.*;
import java.math.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Exchange {
  record Line(
      UUID id, String account, LocalDate day, String kind, BigDecimal amount, String category) {}

  interface Check {
    void apply(Line row);
  }

  record AmountCheck(Check next) implements Check {
    public void apply(Line r) {
      next.apply(r);
      if (r.amount() == null
          || r.amount().signum() <= 0
          || r.amount().stripTrailingZeros().scale() > 2) throw bad("Некоректна сума");
    }
  }

  record UniqueCheck(Check next, Set<UUID> seen) implements Check {
    public void apply(Line r) {
      next.apply(r);
      if (!seen.add(r.id())) throw bad("Повтор UUID у джерелі");
    }
  }

  static ResponseStatusException bad(String text) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, text);
  }

  static final List<String> HEADER = List.of("id", "account", "day", "kind", "amount", "category");
  final RestClient ledger =
      RestClient.builder()
          .baseUrl("http://127.0.0.1:" + System.getenv().getOrDefault("SERVICES_LEDGER_PORT", "8081"))
          .requestInterceptor(
              (request, body, next) -> {
                var attrs =
                    (org.springframework.web.context.request.ServletRequestAttributes)
                        org.springframework.web.context.request.RequestContextHolder
                            .currentRequestAttributes();
                String token = attrs.getRequest().getHeader("Authorization");
                if (token != null) request.getHeaders().set("Authorization", token);
                return next.execute(request, body);
              })
          .build();

  List<Line> lines() {
    return Arrays.asList(ledger.get().uri("/exchange-lines").retrieve().body(Line[].class));
  }

  void importLines(List<Line> rows) {
    Check fields =
        r -> {
          if (r.id() == null
              || r.day() == null
              || r.account() == null
              || r.account().isBlank()
              || r.category() == null
              || r.category().isBlank()
              || !("INCOME".equals(r.kind()) || "EXPENSE".equals(r.kind())))
            throw bad("Заповніть поля операції");
        };
    Check check = new UniqueCheck(new AmountCheck(fields), new HashSet<>());
    rows.forEach(check::apply);
    ledger.post().uri("/exchange-lines").body(rows).retrieve().toBodilessEntity();
  }

  @GetMapping("/xlsx")
  public byte[] download() throws IOException {
    try (var book = new XSSFWorkbook();
        var out = new ByteArrayOutputStream()) {
      var sheet = book.createSheet("Операції");
      var header = sheet.createRow(0);
      for (int i = 0; i < HEADER.size(); i++) header.createCell(i).setCellValue(HEADER.get(i));
      int n = 1;
      for (var r : lines()) {
        var row = sheet.createRow(n++);
        var values =
            List.of(
                r.id().toString(),
                r.account(),
                r.day().toString(),
                r.kind(),
                r.amount().toPlainString(),
                r.category());
        for (int i = 0; i < values.size(); i++) row.createCell(i).setCellValue(values.get(i));
      }
      book.write(out);
      return out.toByteArray();
    }
  }

  @PostMapping("/xlsx")
  public void upload(@RequestBody byte[] bytes) {
    List<Line> rows = new ArrayList<>();
    if (bytes.length > 10_000_000) throw bad("Файл завеликий");
    try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      var sheet = book.getSheetAt(0);
      var fmt = new DataFormatter(Locale.ROOT);
      if (sheet.getLastRowNum() > 50000) throw bad("Максимум 50000 рядків");
      for (int i = 0; i < HEADER.size(); i++)
        if (!HEADER.get(i).equals(fmt.formatCellValue(sheet.getRow(0).getCell(i))))
          throw bad("Некоректні заголовки");
      for (int i = 1; i <= sheet.getLastRowNum(); i++) {
        Row row = sheet.getRow(i);
        if (row == null) continue;
        List<String> c = new ArrayList<>();
        for (int k = 0; k < 6; k++) c.add(fmt.formatCellValue(row.getCell(k)).strip());
        if (c.stream().allMatch(String::isBlank)) continue;
        String date =
            row.getCell(2) != null
                    && row.getCell(2).getCellType() == CellType.NUMERIC
                    && DateUtil.isCellDateFormatted(row.getCell(2))
                ? row.getCell(2).getLocalDateTimeCellValue().toLocalDate().toString()
                : c.get(2);
        rows.add(
            new Line(
                UUID.fromString(c.get(0)),
                c.get(1),
                LocalDate.parse(date),
                c.get(3),
                new BigDecimal(c.get(4).replace(',', '.')),
                c.get(5)));
      }
    } catch (Exception ex) {
      throw bad("Перевірте XLSX: " + ex.getMessage());
    }
    importLines(rows);
  }

  Connection external() throws SQLException {
    var user =
        ledger
            .get()
            .uri("/identity/me")
            .retrieve()
            .body(com.fasterxml.jackson.databind.JsonNode.class);
    long id = user.required("id").asLong();
    var connection =
        DriverManager.getConnection(
            System.getenv()
                .getOrDefault("EXTERNAL_URL", "jdbc:postgresql://localhost:55433/exchange"),
            System.getenv().getOrDefault("EXTERNAL_USER", "exchange"),
            System.getenv().getOrDefault("EXTERNAL_PASSWORD", "local-exchange"));
    try (var statement = connection.createStatement()) {
      String schema = "finance_user_" + Long.toUnsignedString(id);
      statement.execute("create schema if not exists " + schema);
      connection.setSchema(schema);
      statement.execute(
          "create table if not exists finance_entries(id uuid primary key,account text not null,day"
              + " date not null,kind text not null,amount numeric(18,2) not null,category text not"
              + " null)");
      return connection;
    } catch (SQLException ex) {
      connection.close();
      throw ex;
    }
  }

  @PostMapping("/external/export")
  public void exportDb() throws SQLException {
    var rows = lines();
    try (var db = external()) {
      db.setAutoCommit(false);
      try (var ddl = db.createStatement()) {
        ddl.execute(
            "create table if not exists finance_entries(id uuid primary key,account text not"
                + " null,day date not null,kind text not null,amount numeric(18,2) not"
                + " null,category text not null)");
      }
      try (var insert =
          db.prepareStatement(
              """
              insert into finance_entries(id,account,day,kind,amount,category) values (?,?,?,?,?,?)
              on conflict(id) do update set account=excluded.account,day=excluded.day,kind=excluded.kind,amount=excluded.amount,category=excluded.category
              """)) {
        for (var r : rows) {
          insert.setObject(1, r.id());
          insert.setString(2, r.account());
          insert.setObject(3, r.day());
          insert.setString(4, r.kind());
          insert.setBigDecimal(5, r.amount());
          insert.setString(6, r.category());
          insert.addBatch();
        }
        insert.executeBatch();
      }
      db.commit();
    }
  }

  @PostMapping("/external/import")
  public void importDb() throws SQLException {
    List<Line> rows = new ArrayList<>();
    try (var db = external();
        var q = db.createStatement();
        var rs = q.executeQuery("select * from finance_entries order by id")) {
      while (rs.next())
        rows.add(
            new Line(
                rs.getObject("id", UUID.class),
                rs.getString("account"),
                rs.getObject("day", LocalDate.class),
                rs.getString("kind"),
                rs.getBigDecimal("amount"),
                rs.getString("category")));
    }
    importLines(rows);
  }
}
