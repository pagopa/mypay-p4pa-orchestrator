package it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import org.apache.commons.lang3.StringUtils;

/** Result of reading the identifiers from a reject CSV. */
public abstract class RejectLogicalKeyCollection {
  public static final String PAIR_COMPONENT_SEPARATOR = "|";
  public static final String LOGICAL_KEY_SEPARATOR = ",";

  public abstract boolean hasRows();
  public abstract String format();

  protected static String normalize(String value) {
    if (StringUtils.isBlank(value)) {
      throw invalidKey("Reject logical key must be non-empty and cannot contain separators");
    }
    String key = value.trim();
    if (key.isEmpty() || key.indexOf(LOGICAL_KEY_SEPARATOR) >= 0 || key.indexOf(PAIR_COMPONENT_SEPARATOR) >= 0) {
      throw invalidKey("Reject logical key must be non-empty and cannot contain separators");
    }
    return key;
  }

  protected static InvalidValueException invalidKey(String message) {
    return new InvalidValueException("INVALID_REJECT_LOGICAL_KEY", message);
  }
}
