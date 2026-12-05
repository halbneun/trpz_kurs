package ua.accounting.reports;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Reports {
  record Row(String kind, String category, BigDecimal amount) {}

  interface Format {
    byte[] render(List<Row> rows);

    String mediaType();
  }

  static final class TextFormat implements Format {
    public byte[] render(List<Row> rows) {
      var out = new StringBuilder();
      for (var r : rows)
        out.append(r.kind().equals("INCOME") ? "Дохід" : "Витрата")
            .append(" · ")
            .append(r.category())
            .append(" · ")
            .append(r.amount())
            .append(" грн\n");
      String text = out.isEmpty() ? "Немає операцій за період" : out.toString();
      return text.getBytes(StandardCharsets.UTF_8);
    }

    public String mediaType() {
      return "text/plain;charset=UTF-8";
    }
  }

  static final class CsvFormat implements Format {
    public byte[] render(List<Row> rows) {
      var out = new StringBuilder("kind,category,amount\r\n");
      for (var r : rows)
        out.append(r.kind())
            .append(",\"")
            .append(r.category().replace("\"", "\"\""))
            .append("\",")
            .append(r.amount())
            .append("\r\n");
      return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    public String mediaType() {
      return "text/csv;charset=UTF-8";
    }
  }

  static final class XlsxFormat implements Format {
    public byte[] render(List<Row> rows) {
      try (var book = new XSSFWorkbook();
          var bytes = new ByteArrayOutputStream()) {
        var sheet = book.createSheet("Звіт");
        var header = sheet.createRow(0);
        header.createCell(0).setCellValue("Тип");
        header.createCell(1).setCellValue("Категорія");
        header.createCell(2).setCellValue("Сума, UAH");
        int i = 0;
        for (var r : rows) {
          var row = sheet.createRow(++i);
          row.createCell(0).setCellValue(r.kind());
          row.createCell(1).setCellValue(r.category());
          row.createCell(2).setCellValue(r.amount().doubleValue());
        }
        for (int col = 0; col < 3; col++) sheet.autoSizeColumn(col);
        book.write(bytes);
        return bytes.toByteArray();
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }

    public String mediaType() {
      return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    }
  }

  abstract static class Report {
    protected final Format format;

    Report(Format format) {
      this.format = Objects.requireNonNull(format);
    }

    abstract List<Row> calculate(List<Row> rows);

    final byte[] render(List<Row> rows) {
      return format.render(calculate(rows));
    }

    final String mediaType() {
      return format.mediaType();
    }
  }

  static final class DetailedReport extends Report {
    DetailedReport(Format format) {
      super(format);
    }

    List<Row> calculate(List<Row> rows) {
      return List.copyOf(rows);
    }
  }

  static final class TotalsReport extends Report {
    TotalsReport(Format format) {
      super(format);
    }

    List<Row> calculate(List<Row> rows) {
      Map<String, BigDecimal> sums = new TreeMap<>();
      rows.forEach(r -> sums.merge(r.kind(), r.amount(), BigDecimal::add));
      return sums.entrySet().stream().map(e -> new Row(e.getKey(), "Разом", e.getValue())).toList();
    }
  }

  static Report report(boolean totals, Format format) {
    return totals ? new TotalsReport(format) : new DetailedReport(format);
  }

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

  @GetMapping("/categories")
  public Row[] categories(
      @RequestParam LocalDate start,
      @RequestParam LocalDate end,
      @RequestParam(required = false) Long accountId,
      @RequestParam(defaultValue = "") String category) {
    if (start.isAfter(end))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Перевірте період");
    return ledger
        .get()
        .uri(
            uri -> {
              var q =
                  uri.path("/statistics-data")
                      .queryParam("start", start)
                      .queryParam("end", end)
                      .queryParam("category", "{category}");
              if (accountId != null) q.queryParam("accountId", accountId);
              return q.build(category);
            })
        .retrieve()
        .body(Row[].class);
  }

  private ResponseEntity<byte[]> build(
      Report report, LocalDate start, LocalDate end, Long accountId, String category) {
    var rows = Arrays.asList(categories(start, end, accountId, category));
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_TYPE, report.mediaType())
        .body(report.render(rows));
  }

  @GetMapping("/summary")
  public ResponseEntity<byte[]> summary(
      @RequestParam LocalDate start,
      @RequestParam LocalDate end,
      @RequestParam(defaultValue = "false") boolean totals,
      @RequestParam(defaultValue = "false") boolean csv,
      @RequestParam(required = false) Long accountId,
      @RequestParam(defaultValue = "") String category) {
    Format format = csv ? new CsvFormat() : new TextFormat();
    return build(report(totals, format), start, end, accountId, category);
  }

  @GetMapping("/xlsx")
  public ResponseEntity<byte[]> spreadsheet(
      @RequestParam LocalDate start,
      @RequestParam LocalDate end,
      @RequestParam(defaultValue = "false") boolean totals,
      @RequestParam(required = false) Long accountId,
      @RequestParam(defaultValue = "") String category) {
    return build(report(totals, new XlsxFormat()), start, end, accountId, category);
  }
}
