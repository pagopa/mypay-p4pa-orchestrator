package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import com.opencsv.bean.CsvToBean;
import com.opencsv.bean.CsvToBeanBuilder;
import com.opencsv.bean.HeaderColumnNameMappingStrategy;
import com.opencsv.exceptions.CsvException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.PushbackReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.function.Function;

import static com.opencsv.enums.CSVReaderNullFieldIndicator.EMPTY_SEPARATORS;

/** Reads UTF-8 CSV files, including inherited DTO fields, through a streaming row processor. */
@Slf4j
@Service
public class CsvService {
  private final char separator;
  private final char quoteChar;

  public CsvService(@Value("${csv.separator}") char separator,
                    @Value("${csv.quote-char}") char quoteChar) {
    this.separator = separator;
    this.quoteChar = quoteChar;
  }

  /**
   * Reads a CSV file and processes it using the provided row processor.
   *
   * <p>This method ensures that the file is properly closed after processing
   * by requiring a processing function that consumes the iterator. A leading UTF-8 BOM is
   * skipped, and rows are mapped by header name. Parsing stops at the first invalid record,
   * without retaining a collection of parsing errors. Incomplete consumption also causes the
   * result to be rejected; other processor exceptions propagate unchanged.</p>
   *
   * <p>To optimize memory usage in batch processing, this method uses {@code CsvToBean.iterator()}
   * instead of {@code parse()} or {@code stream()}. This avoids materializing all mapped records
   * before invoking the processor.</p>
   *
   * @param <T>          The generic type of the DTO to which CSV rows will be mapped.
   * @param <R>          The type of the result returned by the processing function.
   * @param csvFilePath  The path to the CSV file to read.
   * @param typeClass    The class type to map each row of the CSV to.
   * @param rowProcessor A function that consumes the iterator; parsing errors are thrown
   *                     immediately rather than collected.
   * @return The result produced by the row processor.
   * @throws InvalidFileException if the file cannot be read, contains invalid CSV data or the
   *                              processor leaves rows unread
   */
  public <T, R> R readCsv(Path csvFilePath,
                          Class<T> typeClass,
                          Function<Iterator<T>, R> rowProcessor) {

    try (PushbackReader reader = new PushbackReader(Files.newBufferedReader(csvFilePath, StandardCharsets.UTF_8))) {
      int first = reader.read();
      if (first != -1 && first != '\uFEFF') {
        reader.unread(first);
      }

      HeaderColumnNameMappingStrategy<T> strategy = new HeaderColumnNameMappingStrategy<>();
      strategy.setType(typeClass);
      CsvToBean<T> csvToBean = new CsvToBeanBuilder<T>(reader)
        .withType(typeClass)
        .withMappingStrategy(strategy)
        .withSeparator(separator)
        .withQuoteChar(quoteChar)
        .withIgnoreLeadingWhiteSpace(true)
        .withFieldAsNull(EMPTY_SEPARATORS)
        .withThrowExceptions(true)
        .build();

      Iterator<T> rows = csvToBean.iterator();
      R result = rowProcessor.apply(rows);
      if (rows.hasNext()) {
        throw new IOException("CSV processor did not consume all rows");
      }
      return result;
    } catch (IOException e) {
      throw new InvalidFileException("Cannot read CSV " + csvFilePath.getFileName(), e);
    } catch (RuntimeException e) {
      if (e.getCause() instanceof CsvException || e.getCause() instanceof IOException) {
        throw new InvalidFileException("Invalid CSV " + csvFilePath.getFileName(), e);
      }
      throw e;
    }
  }
}
