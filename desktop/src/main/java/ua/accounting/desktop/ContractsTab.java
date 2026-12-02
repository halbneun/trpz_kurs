package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.Map;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;

final class ContractsTab extends Forms {
  ContractsTab(Desktop ui) {
    super(ui);
  }

  void install() {
    var kind = choice("Депозит", "Кредит");
    var name = field("Назва договору");
    var principal = field("Основна сума");
    var rate = field("Річна ставка, %");
    var months = field("Строк, місяців");
    var date = new DatePicker(LocalDate.now());
    var repayment = choice("Диференційований", "Ануїтетний");
    var cap = new CheckBox("Капіталізація за вкладом");
    var list = new ListView<JsonNode>();
    var periods = new ListView<JsonNode>();
    var actual = field("Фактичні відсотки у валюті договору");
    list.setPrefHeight(110);
    periods.setPrefHeight(180);
    Desktop.Action reload =
        () -> {
          rows(
              list,
              "ledger/contracts?accountId=" + ui.id(),
              r ->
                  r.path("name").asText()
                      + " · "
                      + r.path("principal").asText()
                      + " · "
                      + r.path("rate").asText()
                      + "%");
          periods.getItems().clear();
        };
    Desktop.Action schedule =
        () ->
            rows(
                periods,
                "ledger/contracts/" + selected(list).path("id").asLong() + "/schedule",
                r ->
                    r.path("due").asText()
                        + " · основна сума "
                        + r.path("principalPayment").asText()
                        + " · відсотки "
                        + r.path("expected").asText()
                        + " · фактично "
                        + r.path("actual").asText("—")
                        + " · відхилення "
                        + r.path("difference").asText("—"));
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (o, a, b) -> {
              periods.getItems().clear();
              if (b != null) ui.attempt(schedule);
            });
    var interval = choice("1", "3", "6", "12");
    ui.tab(
        "Договори",
        new Label("Вклад: фактичні дні / 365. Кредит: щомісячна ставка = річна / 12."),
        new HBox(8, repayment, new Label("Інтервал вкладу, місяців"), interval),
        new HBox(8, kind, name, principal),
        new HBox(8, rate, months, date),
        cap,
        new HBox(
            8,
            ui.button(
                "Додати договір",
                () -> {
                  Api.post(
                      "ledger/contracts",
                      Map.of(
                          "account",
                          ui.id(),
                          "name",
                          name.getText(),
                          "kind",
                          kind.getValue().equals("Депозит") ? "DEPOSIT" : "LOAN",
                          "principal",
                          number(principal),
                          "rate",
                          number(rate),
                          "start",
                          date.getValue().toString(),
                          "months",
                          Integer.parseInt(months.getText()),
                          "intervalMonths",
                          Integer.parseInt(interval.getValue()),
                          "capitalized",
                          cap.isSelected(),
                          "repayment",
                          repayment.getValue().equals("Ануїтетний")
                              ? "ANNUITY"
                              : "DIFFERENTIATED"));
                  reload.run();
                }),
            ui.button("Договори активного рахунку", reload)),
        list,
        periods,
        new HBox(
            8,
            actual,
            ui.button(
                "Звірити вибраний період",
                () -> {
                  Api.post(
                      "ledger/contracts/" + selected(list).path("id").asLong() + "/accruals",
                      Map.of(
                          "due", selected(periods).path("due").asText(), "actual", number(actual)));
                  schedule.run();
                })));
  }
}
