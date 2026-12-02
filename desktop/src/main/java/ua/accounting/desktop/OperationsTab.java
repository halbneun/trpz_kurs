package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;

final class OperationsTab extends Forms {
  OperationsTab(Desktop ui) {
    super(ui);
  }

  void install() {
    var list = new ListView<JsonNode>();
    var query = field("Категорія, опис або тег");
    var date = new DatePicker(LocalDate.now());
    var type = choice("Витрата", "Дохід");
    var amount = field("Сума");
    var category = field("Категорія");
    var desc = field("Опис");
    var tags = field("Теги");
    var journal = new Label();
    Desktop.Action reload =
        () ->
            rows(
                list,
                "ledger/operations?accountId="
                    + ui.id()
                    + "&search="
                    + URLEncoder.encode(query.getText(), StandardCharsets.UTF_8),
                r ->
                    r.path("day").asText()
                        + " · "
                        + r.path("category").asText()
                        + " · "
                        + r.path("amount").asText()
                        + " грн · "
                        + r.path("status").asText()
                        + " · "
                        + r.path("tags").asText());
    java.util.function.Supplier<String> selectedPath =
        () -> "ledger/operations/" + selected(list).path("id").asText();
    ui.tab(
        "Журнал",
        new HBox(8, date, type, amount, category),
        new HBox(
            8,
            desc,
            tags,
            ui.button(
                "Запланувати",
                () -> {
                  var e =
                      Map.of(
                          "id",
                          UUID.randomUUID(),
                          "accountId",
                          ui.id(),
                          "day",
                          date.getValue().toString(),
                          "kind",
                          type.getValue().equals("Дохід") ? "INCOME" : "EXPENSE",
                          "amount",
                          number(amount),
                          "category",
                          category.getText());
                  Api.post(
                      "ledger/operations",
                      Map.of("entry", e, "description", desc.getText(), "tags", tags.getText()));
                  reload.run();
                })),
        new HBox(8, query, ui.button("Знайти", reload)),
        list,
        new HBox(
            8,
            ui.button(
                "Провести",
                () -> {
                  Api.post(selectedPath.get() + "/state", Map.of("state", "POSTED"));
                  ui.refresh();
                  reload.run();
                }),
            ui.button(
                "Скасувати",
                () -> {
                  Api.post(selectedPath.get() + "/state", Map.of("state", "CANCELLED"));
                  ui.refresh();
                  reload.run();
                }),
            ui.button(
                "Копіювати на обрану дату",
                () -> {
                  Api.post(selectedPath.get() + "/copy", Map.of("day", date.getValue().toString()));
                  reload.run();
                }),
            ui.button(
                "Переходи",
                () -> {
                  var lines = new StringBuilder();
                  for (var evt : Api.get(selectedPath.get() + "/events"))
                    lines
                        .append(evt.path("at_time").asText())
                        .append(" · ")
                        .append(evt.path("current").asText())
                        .append('\n');
                  journal.setText(lines.toString());
                })),
        journal);
  }
}
