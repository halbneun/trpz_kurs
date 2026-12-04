package ua.accounting.desktop;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;

final class Api {
  static volatile String token;
  static final ObjectMapper JSON = new ObjectMapper();
  private static final HttpClient CLIENT =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

  static byte[] call(String path, String method, byte[] body, String type) throws Exception {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:8080/api/" + path))
            .timeout(Duration.ofSeconds(95))
            .header("Authorization", token == null ? "" : "Bearer " + token)
            .header("Content-Type", type)
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body))
            .build();
    var reply = CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
    if (reply.statusCode() >= 400) {
      String message = new String(reply.body(), java.nio.charset.StandardCharsets.UTF_8);
      try {
        message = JSON.readTree(message).path("message").asText(message);
      } catch (Exception ignored) {
      }
      throw new IllegalArgumentException("HTTP " + reply.statusCode() + " " + message);
    }
    return reply.body();
  }

  static JsonNode get(String path) throws Exception {
    return JSON.readTree(call(path, "GET", null, "application/json"));
  }

  static void post(String path, Object value) throws Exception {
    call(path, "POST", JSON.writeValueAsBytes(value), "application/json");
  }
}
