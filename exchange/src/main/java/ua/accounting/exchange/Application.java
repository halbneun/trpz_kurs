package ua.accounting.exchange;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.web.bind.annotation.RestController
public class Application {
  @org.springframework.web.bind.annotation.GetMapping("/health")
  public String health() { return "ok"; }

  public static void main(String[] args) {
    SpringApplication.run(Application.class, args);
  }
}
