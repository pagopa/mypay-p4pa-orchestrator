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

  public static void validateAtLeastOneSecond(String name, Duration value) {
    validateDurationAtLeast(name, value, Duration.ofSeconds(1));
  }

  public static void validateDurationAtLeast(String name, Duration value, Duration minimum) {
    if (value == null || value.compareTo(minimum) < 0) {
      throw new IllegalArgumentException(name + " must be at least " + minimum.toSeconds() + " seconds");
    }
  }

  public static void validateDurationGreaterThan(String name, Duration timeout, Duration interval) {
    if (timeout.compareTo(interval) < 0) {
      throw new IllegalArgumentException(name + " must be at least status-poll-interval");
    }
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
