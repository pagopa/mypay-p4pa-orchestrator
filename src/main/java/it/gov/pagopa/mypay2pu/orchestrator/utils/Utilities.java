package it.gov.pagopa.mypay2pu.orchestrator.utils;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import org.slf4j.MDC;

import java.net.URI;
import java.time.Duration;

public class Utilities {
  private Utilities() {}

  public static String getTraceId() {
    return MDC.get("traceId");
  }

  public static String removePiiFromURI(URI uri) {
    return uri != null
      ? uri.toString().replaceAll("=[^&]*", "=***")
      : null;
  }

  public static void validatePositiveWholeSeconds(String name, Duration value) {
    if (!isWholeSecondsAtLeast(value, Duration.ofSeconds(1))) {
      throw new IllegalArgumentException(name + " must be a positive whole number of seconds");
    }
  }

  public static void validateWholeSecondsAtLeast(String name, Duration value, Duration minimum) {
    if (!isWholeSecondsAtLeast(value, minimum)) {
      throw new IllegalArgumentException(name + " must be a whole number of seconds and at least "
        + minimum.toSeconds() + " seconds");
    }
  }

  public static void validateTimeoutAtLeastPollInterval(String name, Duration timeout, Duration interval) {
    if (timeout.compareTo(interval) < 0) {
      throw new IllegalArgumentException(name + " must be at least status-poll-interval");
    }
  }

  private static boolean isWholeSecondsAtLeast(Duration value, Duration minimum) {
    return value != null && value.compareTo(minimum) >= 0 && value.getNano() == 0;
  }

  public static Integer toNonNegativeInteger(Long value, String fieldName) {
    if (value == null) {
      return null;
    }
    int intValue;
    try {
      intValue = Math.toIntExact(value);
    } catch (ArithmeticException exception) {
      throw new InvalidValueException(
        "TRANSFER_INVALID_UPLOAD_DETAILS",
        "%s exceeds the supported range".formatted(fieldName)
      );
    }
    if (intValue < 0) {
      throw new InvalidValueException(
        "TRANSFER_INVALID_UPLOAD_DETAILS",
        "%s must not be negative".formatted(fieldName)
      );
    }
    return intValue;
  }
}
