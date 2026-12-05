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
    var from = new DatePicker();
    from.setPromptText("Дата від");
    var until = new DatePicker();
    until.setPromptText("Дата до");
    var min = field("Сума від");
    var max = field("Сума до");
    var person = field("ID учасника");
    var allAccounts = new CheckBox("Усі доступні рахунки");
    Desktop.Action reload =
        () ->
            rows(
                list,
                "ledger/operations?"
                    + (allAccounts.isSelected() ? "" : "accountId=" + ui.id())
                    + (from.getValue() == null ? "" : "&start=" + from.getValue())
                    + (until.getValue() == null ? "" : "&end=" + until.getValue())
                    + (min.getText().isBlank() ? "" : "&minimum=" + number(min))
                    + (max.getText().isBlank() ? "" : "&maximum=" + number(max))
                    + (person.getText().isBlank()
                        ? ""
                        : "&participant=" + Long.parseLong(person.getText()))
                    + "&search="
                    + URLEncoder.encode(query.getText(), StandardCharsets.UTF_8),
                r ->
                    r.path("day").asText()
                        + " · "
                        + r.path("category").asText()
                        + " · "
                        + r.path("amount").asText()
                        + " · "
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
        new HBox(
            8,
            ui.button(
                "Завантажити для змін",
                () -> {
                  var row = selected(list);
                  date.setValue(LocalDate.parse(row.path("day").asText()));
                  type.setValue(row.path("kind").asText().equals("INCOME") ? "Дохід" : "Витрата");
                  amount.setText(row.path("amount").asText());
                  category.setText(row.path("category").asText());
                  desc.setText(row.path("description").asText());
                  tags.setText(row.path("tags").asText());
                }),
            ui.button(
                "Зберегти зміни вибраного запису",
                () -> {
                  var row = selected(list);
                  var e =
                      Map.of(
                          "id",
                          row.path("id").asText(),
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
                  Api.call(
                      selectedPath.get(),
                      "PUT",
                      Api.JSON.writeValueAsBytes(
                          Map.of(
                              "entry", e, "description", desc.getText(), "tags", tags.getText())),
                      "application/json");
                  reload.run();
                })),
        new HBox(8, from, until, min, max),
        new HBox(8, query, person, allAccounts, ui.button("Знайти", reload)),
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
