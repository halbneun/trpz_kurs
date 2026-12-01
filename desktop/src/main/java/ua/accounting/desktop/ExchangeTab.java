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
            "Імпорт Excel",
            () -> {
              var f = file("*.xlsx", false);
              if (f != null) {
                Api.call(
                    "exchange/xlsx",
                    "POST",
                    Files.readAllBytes(f.toPath()),
                    "application/octet-stream");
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
