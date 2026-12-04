package ua.accounting.desktop;

import java.util.Map;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

class SignIn {
  static void show(Stage window) {
    var mail = new TextField();
    mail.setPromptText("Електронна адреса");
    var pass = new PasswordField();
    pass.setPromptText("Пароль");
    var invite = new TextField();
    invite.setPromptText("Код запрошення до сім’ї (за наявності)");
    var message = new Label();
    message.setWrapText(true);
    var login = new Button("Увійти");
    login.setId("login");
    mail.setId("email");
    pass.setId("password");
    login.setDefaultButton(true);
    var register = new Button("Зареєструватися");
    java.util.function.Consumer<String> submit =
        action -> {
          try {
            var reply =
                Api.call(
                    "ledger/identity/" + action,
                    "POST",
                    Api.JSON.writeValueAsBytes(
                        Map.of(
                            "email",
                            mail.getText(),
                            "password",
                            pass.getText(),
                            "invite",
                            invite.getText())),
                    "application/json");
            Api.token = Api.JSON.readTree(reply).required("token").asText();
            pass.clear();
            new Desktop().open(window);
          } catch (Exception ex) {
            message.setText(ex.getMessage());
          }
        };
    login.setOnAction(e -> submit.accept("login"));
    register.setOnAction(e -> submit.accept("register"));
    var page =
        new VBox(
            12,
            new Label("Особиста бухгалтерія"),
            mail,
            pass,
            invite,
            new HBox(10, login, register),
            new Label("Реєстрація без коду створює нове домогосподарство."),
            message);
    page.setPadding(new Insets(24));
    window.setTitle("Вхід до особистої бухгалтерії");
    window.setScene(new Scene(page, 550, 340));
    window.show();
  }
}
