package it.gov.pagopa.mypay2pu.orchestrator.validation;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;

public final class RejectLogicalKeyValidator {
  private RejectLogicalKeyValidator() {
  }

  public static String normalize(String value) {
    if (value == null || value.isBlank()) {
      throw invalidKey("Reject logical key must be non-empty and cannot contain separators");
    }
    String key = value.trim();
    if (key.isEmpty() || key.indexOf(',') >= 0 || key.indexOf('|') >= 0) {
      throw invalidKey("Reject logical key must be non-empty and cannot contain separators");
    }
    return key;
  }

  public static InvalidValueException invalidKey(String message) {
    return new InvalidValueException("INVALID_REJECT_LOGICAL_KEY", message);
  }
}
