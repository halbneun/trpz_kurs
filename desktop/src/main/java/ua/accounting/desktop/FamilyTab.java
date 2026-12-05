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
    var deadline = new DatePicker(LocalDate.now().plusMonths(6));
    var contributors = new TextArea();
    contributors.setEditable(false);
    contributors.setPrefRowCount(2);
    var expense = field("Категорія витрати з фонду");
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
            deadline,
            ui.button(
                "Створити ціль",
                () -> {
                  Api.post(
                      "ledger/goals",
                      Map.of(
                          "name",
                          name.getText(),
                          "target",
                          number(target),
                          "deadline",
                          deadline.getValue().toString()));
                  refresh.run();
                })),
        goals,
        ui.button(
            "Внески до вибраної цілі",
            () -> {
              var out = new StringBuilder();
              for (var row : Api.get("ledger/contributions/" + selected(goals).path("id").asLong()))
                out.append(row.path("booked_day").asText())
                    .append(" · учасник ")
                    .append(row.path("user_id").asText())
                    .append(" · ")
                    .append(row.path("amount").asText())
                    .append(" грн")
                    .append(System.lineSeparator());
              contributors.setText(out.toString());
            }),
        contributors,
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
        new HBox(
            8,
            expense,
            ui.button(
                "Витратити вказану суму з цілі",
                () -> {
                  Api.post(
                      "ledger/fund-spending",
                      Map.of(
                          "id",
                          UUID.randomUUID(),
                          "goal",
                          selected(goals).path("id").asLong(),
                          "day",
                          LocalDate.now().toString(),
                          "amount",
                          number(amount),
                          "category",
                          expense.getText()));
                  refresh.run();
                })),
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
    var onlyActive = new CheckBox("Активний рахунок");
    var byCategory = field("Фільтр категорії");
    java.util.function.Supplier<String> filter =
        () ->
            (onlyActive.isSelected() ? "&accountId=" + ui.id() : "")
                + "&category="
                + java.net.URLEncoder.encode(byCategory.getText(), StandardCharsets.UTF_8);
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
                + totals.isSelected()
                + filter.get();
    var capital =
        ui.button(
            "Капітал на кінцеву дату",
            () -> {
              var data = Api.get("ledger/capital?day=" + end.getValue());
              var lines = new StringBuilder();
              for (var r : data.path("rows"))
                lines
                    .append(r.path("name").asText())
                    .append(" · ")
                    .append(r.path("balance").asText())
                    .append(" ")
                    .append(r.path("currency").asText())
                    .append(" · ")
                    .append(r.path("uah").asText())
                    .append(" UAH")
                    .append(System.lineSeparator());
              result.setText(
                  lines
                      + "Фонд: "
                      + data.path("fund").asText()
                      + " грн. Капітал: "
                      + data.path("total").asText()
                      + " грн");
            });
    var trend =
        ui.button(
            "Динаміка активного рахунку",
            () -> {
              var data =
                  Api.get(
                      "ledger/balance-history?accountId="
                          + ui.id()
                          + "&start="
                          + start.getValue()
                          + "&end="
                          + end.getValue());
              var lines = new StringBuilder();
              for (var r : data)
                lines
                    .append(r.path("day").asText())
                    .append(" · ")
                    .append(r.path("balance").asText())
                    .append(" ")
                    .append(ui.currency())
                    .append(System.lineSeparator());
              result.setText(lines.toString());
            });
    var budgetValue = field("План, грн");
    var budgetCategory = field("Категорія бюджету");
    var budgets = new TextArea();
    budgets.setEditable(false);
    budgets.setPrefRowCount(3);
    Desktop.Action loadBudget =
        () -> {
          var out = new StringBuilder();
          for (var r : Api.get("ledger/budget?day=" + end.getValue()))
            out.append(r.path("category").asText())
                .append(" · план ")
                .append(r.path("planned").asText())
                .append(" · факт ")
                .append(r.path("actual").asText())
                .append(" · залишилось ")
                .append(r.path("remaining").asText())
                .append(System.lineSeparator());
          budgets.setText(out.toString());
        };
    var chart = new javafx.scene.chart.PieChart();
    chart.setTitle("Витрати за категоріями");
    chart.setPrefHeight(240);
    result.setPrefRowCount(6);
    var grid = new TableView<JsonNode>();
    grid.setPrefHeight(160);
    Map<String, String> columns = new LinkedHashMap<>();
    columns.put("kind", "Тип");
    columns.put("category", "Категорія");
    columns.put("amount", "Сума, UAH");
    columns.forEach(
        (key, title) -> {
          var col = new TableColumn<JsonNode, String>(title);
          col.setCellValueFactory(
              x -> new javafx.beans.property.SimpleStringProperty(x.getValue().path(key).asText()));
          grid.getColumns().add(col);
        });
    ui.tab(
        "Статистика",
        new HBox(8, onlyActive, byCategory),
        new HBox(8, start, end, totals),
        new HBox(
            8,
            ui.button(
                "Показати",
                () -> {
                  result.setText(
                      new String(
                          Api.call(path.get(), "GET", null, "text/plain"), StandardCharsets.UTF_8));
                  chart.getData().clear();
                  grid.getItems().clear();
                  for (var row :
                      Api.get(
                          "reports/categories?start="
                              + start.getValue()
                              + "&end="
                              + end.getValue()
                              + filter.get())) {
                    grid.getItems().add(row);
                    if (row.path("kind").asText().equals("EXPENSE"))
                      chart
                          .getData()
                          .add(
                              new javafx.scene.chart.PieChart.Data(
                                  row.path("category").asText(), row.path("amount").asDouble()));
                  }
                }),
            ui.button(
                "Зберегти CSV",
                () -> {
                  var f = file("*.csv", true);
                  if (f != null)
                    Files.write(
                        f.toPath(), Api.call(path.get() + "&csv=true", "GET", null, "text/plain"));
                })),
        new HBox(
            8,
            capital,
            trend,
            ui.button(
                "Зберегти XLSX",
                () -> {
                  var f = file("*.xlsx", true);
                  if (f != null)
                    Files.write(
                        f.toPath(),
                        Api.call(
                            path.get().replace("reports/summary?", "reports/xlsx?"),
                            "GET",
                            null,
                            "application/octet-stream"));
                })),
        grid,
        result,
        chart,
        new Label("Бюджет за місяць кінцевої дати"),
        new HBox(
            8,
            budgetCategory,
            budgetValue,
            ui.button(
                "Записати план",
                () -> {
                  Api.post(
                      "ledger/budget",
                      Map.of(
                          "month",
                          end.getValue().toString(),
                          "category",
                          budgetCategory.getText(),
                          "planned",
                          number(budgetValue)));
                  loadBudget.run();
                }),
            ui.button("План і факт", loadBudget)),
        budgets);
  }
}
