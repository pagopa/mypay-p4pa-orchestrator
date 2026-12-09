package it.gov.pagopa.mypay2pu.orchestrator.service.operations.reject;

import it.gov.pagopa.mypay2pu.orchestrator.validation.RejectLogicalKeyValidator;

import java.util.LinkedHashSet;
import java.util.Set;

/** Collects distinct single keys in their first-seen order. */
public final class SingleRejectLogicalKeyCollection implements RejectLogicalKeyCollection {
  private final Set<String> keys = new LinkedHashSet<>();
  private boolean hasRows;

  public void add(String value) {
    keys.add(RejectLogicalKeyValidator.normalize(value));
    markRow();
  }

  /** Records a row for file types selected by IPA without a logical key. */
  public void markRow() {
    hasRows = true;
  }

  @Override
  public boolean hasRows() {
    return hasRows;
  }

  @Override
  public String format() {
    if (keys.isEmpty()) {
      throw RejectLogicalKeyValidator.invalidKey("Reject logical keys must not be empty");
    }
    return String.join(",", keys);
  }
}
