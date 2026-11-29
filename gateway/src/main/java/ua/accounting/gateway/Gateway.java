package ua.accounting.gateway;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class Gateway {
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
  private final Map<String, Integer> routes =
      Map.of("ledger", 8081, "reports", 8082, "exchange", 8083);

  @RequestMapping("/api/{service}/**")
  public ResponseEntity<byte[]> forward(
      @PathVariable String service,
      HttpServletRequest incoming,
      @RequestBody(required = false) byte[] body)
      throws Exception {
    Integer port = routes.get(service);
    if (port == null) return ResponseEntity.notFound().build();
    String path = incoming.getRequestURI().substring(("/api/" + service).length());
    String query = incoming.getQueryString();
    URI uri = URI.create("http://127.0.0.1:" + port + path + (query == null ? "" : "?" + query));
    HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(90));
    if (incoming.getContentType() != null)
      request.header("Content-Type", incoming.getContentType());
    request.method(
        incoming.getMethod(),
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofByteArray(body));
    HttpResponse<byte[]> reply =
        client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    return ResponseEntity.status(reply.statusCode())
        .header(
            "Content-Type",
            reply.headers().firstValue("Content-Type").orElse("application/octet-stream"))
        .body(reply.body());
  }
}
