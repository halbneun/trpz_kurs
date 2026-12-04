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
  private final Map<String, Integer> routes;

  public Gateway(
      @org.springframework.beans.factory.annotation.Value("${services.ledger.port:8081}") int ledger,
      @org.springframework.beans.factory.annotation.Value("${services.reports.port:8082}") int reports,
      @org.springframework.beans.factory.annotation.Value("${services.exchange.port:8083}") int exchange,
      @org.springframework.beans.factory.annotation.Value("${services.receipts.port:8084}") int receipts) {
    routes = Map.of("ledger", ledger, "reports", reports, "exchange", exchange, "receipts", receipts);
  }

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
    String auth = incoming.getHeader("Authorization");
    if (auth != null) request.header("Authorization", auth);
    if (!service.equals("ledger")) {
      var verify =
          HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + routes.get("ledger") + "/identity/me"))
              .header("Authorization", auth == null ? "" : auth)
              .GET()
              .build();
      if (client.send(verify, HttpResponse.BodyHandlers.discarding()).statusCode() != 200)
        return ResponseEntity.status(401).build();
    }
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
