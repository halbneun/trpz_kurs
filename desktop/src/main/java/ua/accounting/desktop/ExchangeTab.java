package ua.accounting.desktop;

import java.nio.file.Files;
import javafx.scene.control.Label;

final class ExchangeTab extends Forms {
  ExchangeTab(Desktop ui) {
    super(ui);
  }

  void install() {
    ui.tab(
        "Обмін",
        new Label("Доходи й витрати за рахунками"),
        ui.button(
            "Експорт Excel",
            () -> {
              var f = file("*.xlsx", true);
              if (f != null) {
                Files.write(
                    f.toPath(), Api.call("exchange/xlsx", "GET", null, "application/octet-stream"));
                ui.status.setText("Файл записано");
              }
            }),
        ui.button(
            "Експорт CSV",
            () -> {
              var f = file("*.csv", true);
              if (f != null)
                Files.write(f.toPath(), Api.call("exchange/csv", "GET", null, "text/csv"));
            }),
        ui.button(
            "Імпорт Excel або CSV",
            () -> {
              var f = file("*.xlsx,*.csv", false);
              if (f == null) return;
              String path =
                  f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")
                      ? "exchange/csv"
                      : "exchange/xlsx";
              var data = Files.readAllBytes(f.toPath());
              String mime = "application/octet-stream";
              var preview = Api.JSON.readTree(Api.call(path + "?preview=true", "POST", data, mime));
              var dialog =
                  new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.CONFIRMATION);
              dialog.setHeaderText(
                  "Рядків: "
                      + preview.path("count").asInt()
                      + ". Уже є: "
                      + preview.path("existing").asInt());
              var lines = new StringBuilder();
              for (var row : preview.path("sample"))
                lines
                    .append(row.path("day").asText())
                    .append(" · ")
                    .append(row.path("account").asText())
                    .append(" · ")
                    .append(row.path("amount").asText())
                    .append(" · ")
                    .append(row.path("category").asText())
                    .append('\n');
              dialog.setContentText(lines.toString());
              if (dialog.showAndWait().orElse(javafx.scene.control.ButtonType.CANCEL)
                  == javafx.scene.control.ButtonType.OK) {
                Api.call(path, "POST", data, mime);
                ui.refresh();
                ui.status.setText("Імпорт завершено");
              }
            }),
        ui.button(
            "Експорт у зовнішню PostgreSQL",
            () -> {
              Api.post("exchange/external/export", java.util.Map.of());
              ui.status.setText("Дані передано");
            }),
        ui.button(
            "Імпорт із зовнішньої PostgreSQL",
            () -> {
              Api.post("exchange/external/import", java.util.Map.of());
              ui.refresh();
              ui.status.setText("Імпорт завершено");
            }));
  }
}
