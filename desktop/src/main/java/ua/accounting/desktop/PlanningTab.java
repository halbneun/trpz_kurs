package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.HBox;

final class PlanningTab extends Forms {
  PlanningTab(Desktop ui) {
    super(ui);
  }

  void install() {
    var date = new DatePicker(LocalDate.now());
    var end = new DatePicker();
    end.setPromptText("Кінець (необов’язково)");
    var freq = choice("Щомісяця", "Щотижня", "Щодня");
    var amount = field("Сума");
    var category = field("Категорія");
    var kind = choice("Витрата", "Дохід");
    var plans = new ListView<JsonNode>();
    Desktop.Action reload =
        () ->
            rows(
                plans,
                "ledger/plans",
                r ->
                    r.path("category").asText()
                        + " · "
                        + r.path("amount").asText()
                        + " · "
                        + r.path("next_day").asText()
                        + " · "
                        + r.path("state").asText()
                        + (r.path("last_error").isTextual()
                            ? " · помилка: " + r.path("last_error").asText()
                            : ""));
    ui.tab(
        "Планування",
        new Label("Періодичне правило для активного рахунку"),
        new HBox(8, freq, end),
        new HBox(8, date, kind, amount, category),
        ui.button(
            "Створити правило",
            () -> {
              Map<String, Object> rule =
                  new HashMap<>(
                      Map.of(
                          "id",
                          UUID.randomUUID(),
                          "accountId",
                          ui.id(),
                          "day",
                          date.getValue().toString(),
                          "amount",
                          number(amount),
                          "category",
                          category.getText(),
                          "kind",
                          kind.getValue().equals("Дохід") ? "INCOME" : "EXPENSE"));
              rule.put(
                  "frequency",
                  switch (freq.getValue()) {
                    case "Щодня" -> "DAILY";
                    case "Щотижня" -> "WEEKLY";
                    default -> "MONTHLY";
                  });
              if (end.getValue() != null) rule.put("lastDay", end.getValue().toString());
              Api.post("ledger/plans", rule);
              reload.run();
            }),
        new HBox(
            8,
            ui.button("Оновити", reload),
            ui.button(
                "Провести належні",
                () -> {
                  var result =
                      Api.JSON.readTree(
                          Api.call(
                              "ledger/plans/process",
                              "POST",
                              Api.JSON.writeValueAsBytes(Map.of()),
                              "application/json"));
                  reload.run();
                  ui.refresh();
                  ui.status.setText(
                      "Оброблено правил: "
                          + result.path("processed").asInt()
                          + ", з помилкою: "
                          + result.path("failed").asInt());
                }),
            ui.button(
                "Скасувати вибране",
                () -> {
                  Api.post(
                      "ledger/plans/" + selected(plans).path("id").asText() + "/cancel", Map.of());
                  reload.run();
                })),
        plans);
    var expenses = new ListView<JsonNode>();
    var preview = new ImageView();
    preview.setFitWidth(440);
    preview.setPreserveRatio(true);
    ui.tab(
        "Чеки",
        ui.button(
            "Витрати активного рахунку",
            () -> {
              rows(
                  expenses,
                  "ledger/entries?accountId=" + ui.id(),
                  r ->
                      r.path("day").asText()
                          + " · "
                          + r.path("category").asText()
                          + " · "
                          + r.path("amount").asText());
              expenses.getItems().removeIf(r -> !r.path("kind").asText().equals("EXPENSE"));
              preview.setImage(null);
            }),
        expenses,
        new HBox(
            8,
            ui.button(
                "Додати скан",
                () -> {
                  String path = "ledger/receipts/" + selected(expenses).path("id").asText();
                  File file = file("*.png,*.jpg,*.jpeg", false);
                  if (file == null) return;
                  byte[] bytes = Files.readAllBytes(file.toPath());
                  Api.call(
                      path,
                      "PUT",
                      bytes,
                      file.getName().toLowerCase(Locale.ROOT).endsWith(".png")
                          ? "image/png"
                          : "image/jpeg");
                  preview.setImage(new Image(new ByteArrayInputStream(bytes)));
                }),
            ui.button(
                "Переглянути скан",
                () ->
                    preview.setImage(
                        new Image(
                            new ByteArrayInputStream(
                                Api.call(
                                    "ledger/receipts/" + selected(expenses).path("id").asText(),
                                    "GET",
                                    null,
                                    "application/json")))))),
        preview);
  }
}
