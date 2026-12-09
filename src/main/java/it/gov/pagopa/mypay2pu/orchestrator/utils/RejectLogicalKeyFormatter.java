package it.gov.pagopa.mypay2pu.orchestrator.utils;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import org.springframework.data.util.Pair;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.StringJoiner;

/** Collects distinct reject keys and formats them as an Extractor logical key. */
public final class RejectLogicalKeyFormatter {

  public static final String COMMA_DELIMITER = ",";
  public static final String PIPE_DELIMITER = "|";
  private final Set<String> keys = new LinkedHashSet<>();
  private final Set<Pair<String, String>> pairs = new LinkedHashSet<>();
  private boolean hasRows;

  /** Adds a validated key once, preserving its first-seen order. */
  public void add(String value) {
    if (!pairs.isEmpty()) {
      throw invalidKey("Cannot mix single and paired reject logical keys");
    }
    String key = normalize(value);
    keys.add(key);
    markRow();
  }

  /** Adds a validated pair once, preserving both components' alignment. */
  public void addPair(String first, String second) {
    if (!keys.isEmpty()) {
      throw invalidKey("Cannot mix single and paired reject logical keys");
    }
    pairs.add(Pair.of(normalize(first), normalize(second)));
    markRow();
  }

  /** Records a validated row for file types that do not use a logical key. */
  public void markRow() {
    hasRows = true;
  }

  /** Indicates whether at least one validated CSV row was consumed. */
  public boolean hasRows() {
    return hasRows;
  }

  /** Formats values or aligned comma-separated lists separated by a vertical bar. */
  public String format() {
    if (!pairs.isEmpty()) {
      StringJoiner first = new StringJoiner(COMMA_DELIMITER);
      StringJoiner second = new StringJoiner(COMMA_DELIMITER);
      for (Pair<String, String> pair : pairs) {
        first.add(pair.getFirst());
        second.add(pair.getSecond());
      }
      return first + PIPE_DELIMITER + second;
    }
    if (keys.isEmpty()) {
      throw invalidKey("Reject logical keys must not be empty");
    }
    return String.join(COMMA_DELIMITER, keys);
  }

  private String normalize(String value) {
    if (value == null) {
      throw invalidKey("Reject logical key must be non-empty and cannot contain separators");
    }
    String key = value.trim();
    if (key.isEmpty() || value.isBlank() || key.indexOf(COMMA_DELIMITER) >= 0 || key.indexOf(PIPE_DELIMITER) >= 0) {
      throw invalidKey("Reject logical key must be non-empty and cannot contain separators");
    }
    return key;
  }

  private InvalidValueException invalidKey(String message) {
    return new InvalidValueException("INVALID_REJECT_LOGICAL_KEY", message);
  }
}
