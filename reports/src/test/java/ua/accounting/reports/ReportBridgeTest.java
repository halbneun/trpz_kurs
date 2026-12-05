package ua.accounting.reports;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ReportBridgeTest {
  final List<Reports.Row> rows =
      List.of(
          new Reports.Row("EXPENSE", "Продукти", new BigDecimal("150.50")),
          new Reports.Row("EXPENSE", "Транспорт", new BigDecimal("12.50")),
          new Reports.Row("INCOME", "Зарплата", new BigDecimal("1000.00")));

  static String text(byte[] bytes) {
    return new String(bytes, StandardCharsets.UTF_8);
  }

  @Test
  void detailedReportKeepsRowsInEveryFormat() {
    var report = Reports.report(false, new Reports.TextFormat());
    assertInstanceOf(Reports.DetailedReport.class, report);
    assertEquals(
        "Витрата · Продукти · 150.50 грн\nВитрата · Транспорт · 12.50 грн\nДохід · Зарплата · 1000.00 грн\n",
        text(report.render(rows)));
    assertEquals("text/plain;charset=UTF-8", report.mediaType());
  }

  @Test
  void totalsReportUsesTheSameFormats() {
    var csv = Reports.report(true, new Reports.CsvFormat());
    assertInstanceOf(Reports.TotalsReport.class, csv);
    assertEquals(
        "kind,category,amount\r\nEXPENSE,\"Разом\",163.00\r\nINCOME,\"Разом\",1000.00\r\n",
        text(csv.render(rows)));
    assertEquals("text/csv;charset=UTF-8", csv.mediaType());
  }

  @Test
  void emptyPeriodIsExplained() {
    assertEquals(
        "Немає операцій за період",
        text(Reports.report(false, new Reports.TextFormat()).render(List.of())));
  }

  @Test
  void csvEscapesQuotes() {
    var row = List.of(new Reports.Row("EXPENSE", "Кафе \"Ромашка\"", BigDecimal.ONE));
    assertTrue(text(new Reports.CsvFormat().render(row)).contains("\"Кафе \"\"Ромашка\"\"\""));
  }

  @Test
  void xlsxIsAnotherImplementationOfTheSameBridge() throws Exception {
    var report = Reports.report(true, new Reports.XlsxFormat());
    try (var book = new XSSFWorkbook(new ByteArrayInputStream(report.render(rows)))) {
      var sheet = book.getSheetAt(0);
      assertEquals("Тип", sheet.getRow(0).getCell(0).getStringCellValue());
      assertEquals("EXPENSE", sheet.getRow(1).getCell(0).getStringCellValue());
      assertEquals(163.0, sheet.getRow(1).getCell(2).getNumericCellValue(), 0.001);
      assertEquals(1000.0, sheet.getRow(2).getCell(2).getNumericCellValue(), 0.001);
    }
    assertTrue(report.mediaType().contains("spreadsheetml"));
  }

  @Test
  void newFormatNeedsOnlyNewImplementation() {
    Reports.Format markdown =
        new Reports.Format() {
          public byte[] render(List<Reports.Row> data) {
            var out = new StringBuilder("| kind | category | amount |\n");
            data.forEach(
                r -> out.append("| ").append(r.kind()).append(" | ").append(r.category()).append(" | ").append(r.amount()).append(" |\n"));
            return out.toString().getBytes(StandardCharsets.UTF_8);
          }

          public String mediaType() {
            return "text/markdown";
          }
        };
    String output = text(Reports.report(true, markdown).render(rows));
    assertTrue(output.contains("| EXPENSE | Разом | 163.00 |"));
    assertTrue(output.contains("| INCOME | Разом | 1000.00 |"));
  }
}
