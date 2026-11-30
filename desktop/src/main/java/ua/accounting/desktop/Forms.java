package ua.accounting.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.File;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import javafx.scene.control.*;
import javafx.stage.FileChooser;

class Forms {
  final Desktop ui;

  Forms(Desktop ui) {
    this.ui = ui;
  }

  TextField field(String text) {
    TextField f = new TextField();
    f.setPromptText(text);
    return f;
  }

  BigDecimal number(TextField f) {
    return new BigDecimal(f.getText().strip().replace(',', '.'));
  }

  ChoiceBox<String> choice(String... options) {
    ChoiceBox<String> c = new ChoiceBox<>();
    c.getItems().addAll(options);
    c.setValue(options[0]);
    return c;
  }

  File file(String pattern, boolean save) {
    var chooser = new FileChooser();
    chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(pattern, pattern.split(",")));
    return save ? chooser.showSaveDialog(ui.stage) : chooser.showOpenDialog(ui.stage);
  }

  void rows(ListView<JsonNode> list, String path, Function<JsonNode, String> caption)
      throws Exception {
    list.setCellFactory(
        v ->
            new ListCell<>() {
              protected void updateItem(JsonNode row, boolean empty) {
                super.updateItem(row, empty);
                setText(empty || row == null ? null : caption.apply(row));
              }
            });
    list.getItems().clear();
    Api.get(path).forEach(list.getItems()::add);
  }

  JsonNode selected(ListView<JsonNode> list) {
    return Objects.requireNonNull(list.getSelectionModel().getSelectedItem(), "Оберіть рядок");
  }
}
