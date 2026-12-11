package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import com.opencsv.bean.CsvBindByName;
import com.opencsv.exceptions.CsvDataTypeMismatchException;
import com.opencsv.exceptions.CsvMalformedLineException;
import com.opencsv.exceptions.CsvRequiredFieldEmptyException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class CsvServiceTest {
  @TempDir
  Path temporaryDirectory;

  private final CsvService service = new CsvService(';', '"');

  @Test
  void givenInvalidRecordWhenReadCsvThenStopsBeforeProcessorCompletes() throws IOException {
    Path csv = writeCsv("Numero Riga;Codice\n1;OK\nbad;INVALID\n2;AFTER\n");
    AtomicBoolean completed = new AtomicBoolean();

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.readCsv(csv, ErrorRow.class, rows -> {
        rows.forEachRemaining(row -> {});
        completed.set(true);
        return null;
      }));

    assertFalse(completed.get());
    assertInstanceOf(CsvDataTypeMismatchException.class, failure.getCause().getCause());
  }

  @Test
  void readsInheritedFieldsByHeaderWithBomAndQuotedValues() throws IOException {
    Path csv = writeCsv("""
      \uFEFFCodice;Descrizione;Ignorato;Numero Riga
      A1;"Città; centro";extra;3
      """);
    assertEquals('\uFEFF', Files.readString(csv, StandardCharsets.UTF_8).charAt(0));

    List<ErrorRow> rows = service.readCsv(csv, ErrorRow.class, iterator -> {
      List<ErrorRow> result = new ArrayList<>();
      iterator.forEachRemaining(result::add);
      return result;
    });

    assertEquals(1, rows.size());
    assertEquals(3, rows.getFirst().rowNumber);
    assertEquals("A1", rows.getFirst().code);
    assertEquals("Città; centro", rows.getFirst().description);
  }

  @Test
  void rejectsMissingRequiredHeader() throws IOException {
    Path csv = writeCsv("Codice;Descrizione\nA1;test\n");

    InvalidFileException exception = assertThrows(InvalidFileException.class,
      () -> service.readCsv(csv, ErrorRow.class, iterator -> {
        iterator.forEachRemaining(row -> {});
        return null;
      }));
    assertInstanceOf(CsvRequiredFieldEmptyException.class, exception.getCause().getCause());
  }

  @Test
  void rejectsInvalidFieldInsteadOfSkippingRow() throws IOException {
    Path csv = writeCsv("Numero Riga;Codice\n1;OK\nnot-a-number;A1\n2;B2\n");

    InvalidFileException exception = assertThrows(InvalidFileException.class,
      () -> service.readCsv(csv, ErrorRow.class, iterator -> {
        iterator.forEachRemaining(row -> {});
        return null;
      }));
    assertInstanceOf(CsvDataTypeMismatchException.class, exception.getCause().getCause());
  }

  @Test
  void rejectsMalformedQuotedInput() throws IOException {
    Path csv = writeCsv("Numero Riga;Codice\n1;\"unfinished\n");

    InvalidFileException exception = assertThrows(InvalidFileException.class,
      () -> service.readCsv(csv, ErrorRow.class, iterator -> {
        iterator.forEachRemaining(row -> {});
        return null;
      }));
    assertInstanceOf(CsvMalformedLineException.class, exception.getCause().getCause());
  }

  @Test
  void rejectsProcessorThatLeavesRowsUnread() throws IOException {
    Path csv = writeCsv("Numero Riga;Codice\n1;A1\n2;B2\n");

    assertThrows(InvalidFileException.class,
      () -> service.readCsv(csv, ErrorRow.class, Iterator::next));
  }

  @Test
  void readsWithConfiguredSeparator() throws IOException {
    Path csv = writeCsv("Numero Riga,Codice\n4,A1\n");

    ErrorRow row = new CsvService(',', '"').readCsv(csv, ErrorRow.class, Iterator::next);

    assertEquals(4, row.rowNumber);
    assertEquals("A1", row.code);
  }

  @Test
  void wrapsFileAccessFailure() {
    Path missing = temporaryDirectory.resolve("missing.csv");
    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.readCsv(missing, ErrorRow.class, rows -> null));
    assertInstanceOf(IOException.class, failure.getCause());
  }

  @Test
  void preservesRowProcessorBusinessFailure() throws IOException {
    Path csv = writeCsv("Numero Riga;Codice\n1;A\n");
    IllegalArgumentException original = new IllegalArgumentException("Invalid logical key");
    assertSame(original, assertThrows(IllegalArgumentException.class,
      () -> service.readCsv(csv, ErrorRow.class, rows -> { throw original; })));
  }

  private Path writeCsv(String content) throws IOException {
    Path csv = temporaryDirectory.resolve("input.csv");
    Files.writeString(csv, content, StandardCharsets.UTF_8);
    return csv;
  }

  public abstract static class BaseErrorRow {
    @CsvBindByName(column = "Numero Riga", required = true)
    public Integer rowNumber;
  }

  public static class ErrorRow extends BaseErrorRow {
    @CsvBindByName(column = "Codice", required = true)
    public String code;
    @CsvBindByName(column = "Descrizione")
    public String description;
  }
}
