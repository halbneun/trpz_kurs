package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;

final class FamilyTab extends Forms {
  FamilyTab(Desktop ui) {
    super(ui);
  }

  void install() {
    var name = field("Назва цілі");
    var target = field("Цільова сума");
    var amount = field("Сума внеску");
    var goals = new ListView<JsonNode>();
    var total = new Label();
    Desktop.Action refresh =
        () -> {
          rows(
              goals,
              "ledger/goals",
              r ->
                  r.path("name").asText()
                      + " · "
                      + r.path("saved").asText()
                      + " / "
                      + r.path("target").asText()
                      + " грн");
          total.setText(
              "Сімейний фонд: "
                  + goals.getItems().stream()
                      .map(r -> r.path("saved").decimalValue())
                      .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)
                  + " грн");
        };
    var destination = new ComboBox<Desktop.Account>();
    destination.setItems(ui.accounts.getItems());
    var transfer = field("Сума списання");
    var received = field("Сума зарахування в іншій валюті");
    ui.tab(
        "Сімейний фонд",
        total,
        new HBox(
            8,
            name,
            target,
            ui.button(
                "Створити ціль",
                () -> {
                  Api.post(
                      "ledger/goals", Map.of("name", name.getText(), "target", number(target)));
                  refresh.run();
                })),
        goals,
        new HBox(
            8,
            amount,
            ui.button(
                "Внести з активного рахунку",
                () -> {
                  Api.post(
                      "ledger/contributions",
                      Map.of(
                          "id",
                          UUID.randomUUID(),
                          "account",
                          ui.id(),
                          "goal",
                          selected(goals).path("id").asLong(),
                          "amount",
                          number(amount)));
                  refresh.run();
                  ui.refresh();
                }),
            ui.button("Оновити фонд", refresh)),
        new Label("Переказ з активного рахунку на інший"),
        new HBox(
            8,
            destination,
            transfer,
            received,
            ui.button(
                "Переказати",
                () -> {
                  Api.post(
                      "ledger/transfers",
                      Map.of(
                          "source",
                          ui.id(),
                          "destination",
                          Objects.requireNonNull(destination.getValue(), "Оберіть отримувача").id(),
                          "day",
                          LocalDate.now().toString(),
                          "amount",
                          number(transfer),
                          "received",
                          received.getText().isBlank()
                              ? java.math.BigDecimal.ZERO
                              : number(received)));
                  ui.refresh();
                })));
    var start = new DatePicker(LocalDate.now().withDayOfMonth(1));
    var end = new DatePicker(LocalDate.now());
    var totals = new CheckBox("Лише підсумки");
    var result = new TextArea();
    result.setEditable(false);
    java.util.function.Supplier<String> path =
        () ->
            "reports/summary?start="
                + start.getValue()
                + "&end="
                + end.getValue()
                + "&totals="
                + totals.isSelected();
    ui.tab(
        "Статистика",
        new HBox(8, start, end, totals),
        new HBox(
            8,
            ui.button(
                "Показати",
                () ->
                    result.setText(
                        new String(
                            Api.call(path.get(), "GET", null, "text/plain"),
                            StandardCharsets.UTF_8))),
            ui.button(
                "Зберегти CSV",
                () -> {
                  var f = file("*.csv", true);
                  if (f != null)
                    Files.write(
                        f.toPath(), Api.call(path.get() + "&csv=true", "GET", null, "text/plain"));
                })),
        result);
  }
}
