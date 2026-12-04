package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;

final class CategoryTab extends Forms {
  CategoryTab(Desktop ui) {
    super(ui);
  }

  static List<Map<String, Object>> parts(String text) {
    List<Map<String, Object>> rows = new ArrayList<>();
    for (String row : text.lines().toList()) {
      if (row.isBlank()) continue;
      String[] c = row.split("\\|", -1);
      if (c.length != 3)
        throw new IllegalArgumentException("Формат рядка: позиція | категорія | сума");
      rows.add(
          Map.of(
              "item",
              c[0].strip(),
              "category",
              c[1].strip(),
              "amount",
              new BigDecimal(c[2].strip().replace(',', '.'))));
    }
    return rows;
  }

  void install() {
    var list = new ListView<JsonNode>();
    list.setPrefHeight(145);
    var label = field("Назва");
    var root = new CheckBox("Верхній рівень");
    root.setSelected(true);
    Desktop.Action reload = () -> rows(list, "ledger/categories", r -> r.path("path").asText());
    var records = new ListView<JsonNode>();
    records.setPrefHeight(135);
    var split = new TextArea();
    split.setPromptText("Позиція | категорія | сума");
    split.setPrefRowCount(3);
    records.getSelectionModel().selectedItemProperty().addListener((obs, previous, current) -> {
      split.clear();
      if (current != null) ui.attempt(() -> {
        var lines = new ArrayList<String>();
        for (var part : Api.get("ledger/parts/" + current.required("id").asText()))
          lines.add(part.required("item").asText() + " | " + part.required("category").asText()
              + " | " + part.required("amount").asText());
        split.setText(String.join("\n", lines));
      });
    });
    ui.accounts.valueProperty().addListener((obs, previous, current) -> records.getItems().clear());
    ui.tab(
        "Категорії",
        new HBox(
            8,
            label,
            root,
            ui.button(
                "Додати категорію",
                () -> {
                  Map<String, Object> data = new HashMap<>();
                  data.put("name", label.getText());
                  if (!root.isSelected())
                    data.put("parent", selected(list).required("id").asLong());
                  Api.post("ledger/categories", data);
                  reload.run();
                }),
            ui.button("Оновити", reload)),
        list,
        ui.button(
            "Витрати активного рахунку",
            () -> {
              rows(
                  records,
                  "ledger/operations?accountId=" + ui.id(),
                  r ->
                      r.path("day").asText()
                          + " · "
                          + r.path("category").asText()
                          + " · "
                          + r.path("amount").asText());
              records
                  .getItems()
                  .removeIf(
                      r ->
                          !r.path("kind").asText().equals("EXPENSE")
                              || r.path("status").asText().equals("CANCELLED"));
            }),
        records,
        split,
        ui.button(
            "Зберегти розподіл",
            () ->
                Api.post(
                    "ledger/parts/" + selected(records).path("id").asText(),
                    parts(split.getText()))));
  }
}
