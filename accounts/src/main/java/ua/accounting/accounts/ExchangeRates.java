package ua.accounting.accounts;

import com.fasterxml.jackson.databind.*;
import java.math.*;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExchangeRates {
  private final JdbcTemplate db;
  private final ObjectMapper mapper;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();

  public ExchangeRates(JdbcTemplate db, ObjectMapper mapper) {
    this.db = db;
    this.mapper = mapper;
  }

  static CurrencyRegistry.CurrencyInfo currency(String code) {
    return CurrencyRegistry.of(code);
  }

  String account(long id) {
    var found = db.queryForList("select currency from accounts where id=?", String.class, id);
    if (found.isEmpty()) throw Ledger.bad("Рахунок недоступний");
    return found.getFirst();
  }

  BigDecimal rate(String code, LocalDate date) {
    var denomination = currency(code);
    if (denomination.code().equals("UAH")) return BigDecimal.ONE;
    code = denomination.code();
    var cache =
        db.queryForList(
            "select rate from fx_rates where code=? and day=?", BigDecimal.class, code, date);
    if (!cache.isEmpty()) return cache.getFirst();
    try {
      String day = date.format(DateTimeFormatter.BASIC_ISO_DATE);
      var uri =
          URI.create(
              "https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange?valcode="
                  + code
                  + "&date="
                  + day
                  + "&json");
      var response =
          client.send(
              HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) throw new IllegalStateException();
      var row = mapper.readTree(response.body()).path(0);
      if (!code.equals(row.path("cc").asText())
          || !date.format(DateTimeFormatter.ofPattern("dd.MM.uuuu"))
              .equals(row.path("exchangedate").asText())) throw new IllegalStateException();
      var value = new BigDecimal(row.required("rate").asText());
      if (value.signum() <= 0) throw new IllegalStateException();
      db.update(
          "insert into fx_rates(code,day,rate) values(?,?,?) on conflict do nothing",
          code,
          date,
          value);
      return db.queryForObject(
          "select rate from fx_rates where code=? and day=?", BigDecimal.class, code, date);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw unavailable(date, code);
    } catch (Exception ex) {
      throw unavailable(date, code);
    }
  }

  private ResponseStatusException unavailable(LocalDate date, String code) {
    return new ResponseStatusException(
        HttpStatus.SERVICE_UNAVAILABLE, "Немає підтвердженого курсу " + code + " за " + date);
  }
}
