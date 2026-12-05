package ua.accounting.desktop;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

public class Desktop extends Application {
  record Account(long id, String name, String balance, String currency) {
    public String toString() {
      return name + " (" + balance + " " + currency + ")";
    }
  }

  final ComboBox<Account> accounts = new ComboBox<>();
  final TabPane tabs = new TabPane();
  final Label status = new Label();
  final ListView<String> history = new ListView<>();
  Stage stage;

  interface Action {
    void run() throws Exception;
  }

  Button button(String caption, Action action) {
    Button b = new Button(caption);
    b.setOnAction(e -> attempt(action));
    return b;
  }

  void attempt(Action action) {
    try {
      status.setText("");
      action.run();
    } catch (Exception ex) {
      status.setText(
          "Помилка: " + Objects.toString(ex.getMessage(), ex.getClass().getSimpleName()));
    }
  }

  void tab(String name, javafx.scene.Node... items) {
    VBox box = new VBox(10, items);
    box.setPadding(new Insets(16));
    Tab tab = new Tab(name, new ScrollPane(box));
    tab.setClosable(false);
    tabs.getTabs().add(tab);
  }

  String currency() {
    return Objects.requireNonNull(accounts.getValue(), "Оберіть рахунок").currency();
  }

  long id() {
    return Objects.requireNonNull(accounts.getValue(), "Оберіть рахунок").id();
  }

  void refresh() throws Exception {
    Long selected = accounts.getValue() == null ? null : id();
    List<Account> result = new ArrayList<>();
    for (var row : Api.get("ledger/accounts"))
      result.add(
          new Account(
              row.get("id").asLong(),
              row.get("name").asText(),
              row.get("balance").asText(),
              row.path("currency").asText("UAH")));
    accounts.getItems().setAll(result);
    accounts.setValue(
        result.stream()
            .filter(a -> Objects.equals(a.id(), selected))
            .findFirst()
            .orElse(result.isEmpty() ? null : result.get(0)));
    history();
  }

  void history() throws Exception {
    history.getItems().clear();
    if (accounts.getValue() == null) return;
    for (var row : Api.get("ledger/entries?accountId=" + id()))
      history
          .getItems()
          .add(
              row.get("day").asText()
                  + "    "
                  + row.get("category").asText()
                  + "    "
                  + (row.get("kind").asText().equals("EXPENSE") ? "−" : "+")
                  + row.get("amount").asText()
                  + " "
                  + currency());
  }

  public void start(Stage window) {
    SignIn.show(window);
  }

  void open(Stage window) {
    stage = window;
    TextField name = new TextField();
    name.setPromptText("Назва нового рахунку");
    TextField amount = new TextField();
    amount.setPromptText("Сума у валюті рахунку");
    TextField category = new TextField();
    category.setPromptText("Категорія");
    DatePicker date = new DatePicker(LocalDate.now());
    ChoiceBox<String> kind = new ChoiceBox<>();
    kind.getItems().addAll("Дохід", "Витрата");
    kind.setValue("Витрата");
    var currency = new ChoiceBox<String>();
    currency.getItems().addAll("UAH", "USD", "EUR");
    currency.setValue("UAH");
    var newShared = new CheckBox("Спільний");
    var shared = new CheckBox("Спільний доступ до активного рахунку");
    var archived = new CheckBox("Архівний");
    var accountType = new ChoiceBox<String>();
    accountType
        .getItems()
        .addAll("Готівка", "Картка", "Поточний", "Накопичувальний", "Вклад", "Кредит");
    accountType.setValue("Поточний");
    accounts.setOnAction(e -> attempt(this::history));
    tab(
        "Рахунки",
        new HBox(
            8,
            name,
            accountType,
            currency,
            newShared,
            button(
                "Створити",
                () -> {
                  Api.post(
                      "ledger/accounts",
                      Map.of(
                          "name",
                          name.getText(),
                          "kind",
                          accountType.getValue(),
                          "shared",
                          newShared.isSelected(),
                          "currency",
                          currency.getValue()));
                  refresh();
                  name.clear();
                  newShared.setSelected(false);
                })),
        new HBox(
            8,
            archived,
            shared,
            button(
                "Завантажити реквізити",
                () -> {
                  for (var row : Api.get("ledger/accounts"))
                    if (row.path("id").asLong() == id()) {
                      name.setText(row.path("name").asText());
                      accountType.setValue(row.path("kind").asText());
                      shared.setSelected(row.path("shared").asBoolean());
                      archived.setSelected(row.path("archived").asBoolean());
                    }
                }),
            button(
                "Зберегти реквізити",
                () -> {
                  Api.call(
                      "ledger/accounts/" + id(),
                      "PUT",
                      Api.JSON.writeValueAsBytes(
                          Map.of(
                              "name",
                              name.getText(),
                              "kind",
                              accountType.getValue(),
                              "shared",
                              shared.isSelected(),
                              "archived",
                              archived.isSelected())),
                      "application/json");
                  refresh();
                })),
        new HBox(8, date, kind, amount, category),
        button(
            "Записати операцію",
            () -> {
              Api.post(
                  "ledger/entries",
                  Map.of(
                      "id",
                      UUID.randomUUID(),
                      "accountId",
                      id(),
                      "day",
                      date.getValue().toString(),
                      "kind",
                      kind.getValue().equals("Дохід") ? "INCOME" : "EXPENSE",
                      "amount",
                      new BigDecimal(amount.getText().strip().replace(',', '.')),
                      "category",
                      category.getText()));
              amount.clear();
              refresh();
            }),
        history);
    extensions();
    var code = new TextField();
    code.setEditable(false);
    tab(
        "Профіль",
        button(
            "Створити одноразове запрошення",
            () -> {
              var reply =
                  Api.call("ledger/identity/invite", "POST", new byte[0], "application/json");
              code.setText(Api.JSON.readTree(reply).path("code").asText());
            }),
        code,
        button(
            "Вийти з облікового запису",
            () -> {
              Api.post("ledger/identity/logout", Map.of());
              Api.token = null;
              SignIn.show(window);
            }));
    VBox page =
        new VBox(
            10,
            new HBox(12, new Label("Активний рахунок"), accounts, button("Оновити", this::refresh)),
            tabs,
            status);
    page.setPadding(new Insets(12));
    VBox.setVgrow(tabs, Priority.ALWAYS);
    status.setWrapText(true);
    window.setTitle("Особиста бухгалтерія");
    window.setScene(new Scene(page, 950, 600));
    window.show();
    attempt(
        () -> {
          refresh();
          var due = Api.get("ledger/upcoming");
          if (!due.isEmpty()) {
            var next = due.get(0);
            status.setText(
                "Платежів у найближчі 7 днів: "
                    + due.size()
                    + ". Найближчий: "
                    + next.path("day").asText()
                    + " · "
                    + next.path("category").asText()
                    + " · "
                    + next.path("amount").asText()
                    + " "
                    + next.path("currency").asText());
          }
        });
  }

  void extensions() {
    new PlanningTab(this).install();
    new FamilyTab(this).install();
    new ExchangeTab(this).install();
    new ContractsTab(this).install();
    new OperationsTab(this).install();
    new ReceiptEntryTab(this).install();
    new CategoryTab(this).install();
  }

  public static void main(String[] args) {
    launch(args);
  }
}
