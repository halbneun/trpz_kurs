package ua.accounting.receipts;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Recognition {
  record Item(String name, String amount) {}

  record Result(
      String text,
      String suggestedAmount,
      byte[] image,
      String mime,
      String merchant,
      String date,
      List<Item> items) {}

  @PostMapping("/recognize")
  public Result read(@RequestBody byte[] input, @RequestHeader("Content-Type") String type)
      throws Exception {
    if (input.length == 0 || input.length > 8 * 1024 * 1024)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Максимальний розмір 8 МБ");
    Path dir = Files.createTempDirectory("receipt-");
    try {
      Path scan = dir.resolve("source");
      Files.write(scan, input);
      if (type.startsWith("application/pdf")) {
        run(
            dir,
            "pdftoppm",
            "-f",
            "1",
            "-l",
            "1",
            "-singlefile",
            "-scale-to",
            "2000",
            "-png",
            "source",
            "page");
        scan = dir.resolve("page.png");
        type = "image/png";
      }
      run(dir, "tesseract", scan.toString(), "recognized", "-l", "ukr+eng");
      String text = Files.readString(dir.resolve("recognized.txt"));
      var matches =
          Pattern.compile("(?imu)(?:до сплати|сума|разом|total)[^\\r\\n\\d]{0,20}(\\d+[,.]\\d{2})")
              .matcher(text);
      String amount = "";
      while (matches.find()) amount = matches.group(1).replace(',', '.');
      List<Item> items = new ArrayList<>();
      var linePattern = Pattern.compile("^(.+?)" + "\\s+" + "([0-9]+[,.][0-9]{2})$");
      var datePattern = Pattern.compile("([0-3][0-9])[./-]([01][0-9])[./-]([12][0-9]{3})");
      String merchant =
          text.lines().map(String::strip).filter(l -> !l.isBlank()).findFirst().orElse("");
      String date = "";
      var dates = datePattern.matcher(text);
      if (dates.find())
        try {
          date =
              java.time.LocalDate.of(
                      Integer.parseInt(dates.group(3)),
                      Integer.parseInt(dates.group(2)),
                      Integer.parseInt(dates.group(1)))
                  .toString();
        } catch (java.time.DateTimeException ignored) {
        }
      for (String line : text.lines().toList()) {
        if (line.toLowerCase(Locale.ROOT)
            .matches(".*(total|разом|сума|до сплати|пдв|здача|готівка).*")) continue;
        var m = linePattern.matcher(line.strip());
        if (m.matches()) items.add(new Item(m.group(1).strip(), m.group(2).replace(',', '.')));
      }
      return new Result(text, amount, Files.readAllBytes(scan), type, merchant, date, items);
    } finally {
      try (var files = Files.list(dir)) {
        for (Path f : files.toList()) Files.deleteIfExists(f);
      }
      Files.deleteIfExists(dir);
    }
  }

  private void run(Path dir, String... command) throws Exception {
    var process =
        new ProcessBuilder(command)
            .directory(dir.toFile())
            .redirectErrorStream(true)
            .redirectOutput(dir.resolve("engine.log").toFile())
            .start();
    try {
      if (!process.waitFor(35, TimeUnit.SECONDS) || process.exitValue() != 0)
        throw new IOException("Не вдалося розпізнати файл");
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly();
        process.waitFor();
      }
    }
  }
}
