package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;

final class ReceiptEntryTab extends Forms {
  private JsonNode scan;
  private UUID entryId;
  private byte[] pdf;
  private int generation;

  ReceiptEntryTab(Desktop ui) {
    super(ui);
  }

  void install() {
    var text = new TextArea();
    text.setEditable(false);
    var date = new DatePicker(LocalDate.now());
    var amount = field("Сума після перевірки");
    var merchant = field("Продавець");
    var positions = new TextArea();
    positions.setPrefRowCount(4);
    positions.setPromptText("Позиція | категорія | сума");
    var category = field("Категорія витрати");
    ui.tab(
        "Витрата зі скана",
        ui.button(
            "Розпізнати JPG, PNG або PDF",
            () -> {
              var file = file("*.png,*.jpg,*.jpeg,*.pdf", false);
              if (file == null) return;
              int current = ++generation;
              scan = null;
              text.clear();
              amount.clear();
              String name = file.getName().toLowerCase(Locale.ROOT);
              String mime =
                  name.endsWith(".pdf")
                      ? "application/pdf"
                      : name.endsWith(".png") ? "image/png" : "image/jpeg";
              if (Files.size(file.toPath()) > 8 * 1024 * 1024)
                throw new IllegalArgumentException("Скан перевищує 8 МБ");
              ui.status.setText("Розпізнавання чека…");
              Thread.startVirtualThread(
                  () -> {
                    try {
                      byte[] original = Files.readAllBytes(file.toPath());
                      var recognized =
                          Api.JSON.readTree(Api.call("receipts/recognize", "POST", original, mime));
                      StringBuilder suggested = new StringBuilder();
                      for (var item : recognized.path("items")) {
                        String label = item.path("name").asText().replace('|', ' ');
                        var rec =
                            Api.get(
                                "ledger/suggest-category?item="
                                    + java.net.URLEncoder.encode(
                                        label, java.nio.charset.StandardCharsets.UTF_8));
                        suggested
                            .append(label)
                            .append(" | ")
                            .append(rec.path("category").asText())
                            .append(" | ")
                            .append(item.path("amount").asText())
                            .append(System.lineSeparator());
                      }
                      javafx.application.Platform.runLater(
                          () -> {
                            if (generation != current) return;
                            scan = recognized;
                            entryId = UUID.randomUUID();
                            pdf = mime.equals("application/pdf") ? original : null;
                            text.setText(scan.path("text").asText());
                            positions.setText(suggested.toString());
                            merchant.setText(scan.path("merchant").asText());
                            if (!scan.path("date").asText().isBlank())
                              date.setValue(LocalDate.parse(scan.path("date").asText()));
                            amount.setText(scan.path("suggestedAmount").asText());
                            ui.status.setText("Перевірте реквізити перед проведенням");
                          });
                    } catch (Exception ex) {
                      javafx.application.Platform.runLater(
                          () -> {
                            if (generation == current)
                              ui.status.setText("Помилка OCR: " + ex.getMessage());
                          });
                    }
                  });
            }),
        text,
        new HBox(8, date, amount, category, merchant),
        positions,
        ui.button(
            "Підтвердити витрату",
            () -> {
              if (scan == null) throw new IllegalArgumentException("Спочатку виберіть чек");
              var entry =
                  Map.of(
                      "id",
                      entryId,
                      "accountId",
                      ui.id(),
                      "day",
                      date.getValue().toString(),
                      "amount",
                      number(amount),
                      "kind",
                      "EXPENSE",
                      "category",
                      category.getText());
              Map<String, Object> payload = new HashMap<>();
              payload.put("entry", entry);
              payload.put("merchant", merchant.getText());
              payload.put("parts", CategoryTab.parts(positions.getText()));
              payload.put("image", scan.path("image").asText());
              payload.put("mime", scan.path("mime").asText());
              if (pdf != null) payload.put("pdf", pdf);
              Api.post("ledger/scanned-expense", payload);
              pdf = null;
              scan = null;
              text.clear();
              amount.clear();
              ui.refresh();
            }));
  }
}
