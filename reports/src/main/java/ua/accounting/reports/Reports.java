package ua.accounting.reports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Reports {
  record Row(String kind, String category, BigDecimal amount) {}

  interface Format {
    String render(List<Row> rows);
  }

  interface Calculation {
    List<Row> calculate(List<Row> rows);

    default String render(List<Row> rows, Format output) {
      return output.render(calculate(rows));
    }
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

  @GetMapping(value = "/summary", produces = "text/plain;charset=UTF-8")
  public String summary(
      @RequestParam LocalDate start,
      @RequestParam LocalDate end,
      @RequestParam(defaultValue = "false") boolean totals,
      @RequestParam(defaultValue = "false") boolean csv) {
    if (start.isAfter(end))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Перевірте період");
    Row[] rows =
        ledger
            .get()
            .uri("/statistics-data?start={a}&end={b}", start, end)
            .retrieve()
            .body(Row[].class);
    Calculation calculation = totals ? this::totalsByKind : List::copyOf;
    return calculation.render(Arrays.asList(rows), csv ? this::csv : this::text);
  }

  List<Row> totalsByKind(List<Row> data) {
    Map<String, BigDecimal> sums = new TreeMap<>();
    data.forEach(r -> sums.merge(r.kind(), r.amount(), BigDecimal::add));
    return sums.entrySet().stream().map(e -> new Row(e.getKey(), "Разом", e.getValue())).toList();
  }

  String text(List<Row> data) {
    var out = new StringBuilder();
    for (var r : data)
      out.append(r.kind().equals("INCOME") ? "Дохід" : "Витрата")
          .append(" · ")
          .append(r.category())
          .append(" · ")
          .append(r.amount())
          .append(" грн\n");
    return out.isEmpty() ? "Немає операцій за період" : out.toString();
  }

  String csv(List<Row> data) {
    var out = new StringBuilder("kind,category,amount\r\n");
    for (var r : data)
      out.append(r.kind())
          .append(",\"")
          .append(r.category().replace("\"", "\"\""))
          .append("\",")
          .append(r.amount())
          .append("\r\n");
    return out.toString();
  }
}
