package it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey;

import java.util.LinkedHashSet;
import java.util.Set;

/** Collects distinct single keys in their first-seen order. */
public final class SingleRejectLogicalKeyCollection extends RejectLogicalKeyCollection {
  private final Set<String> keys = new LinkedHashSet<>();

  public void add(String value) {
    keys.add(normalize(value));
  }

  @Override
  public boolean hasRows() {
    return !keys.isEmpty();
  }

  @Override
  public String format() {
    if (keys.isEmpty()) {
      throw invalidKey("Reject logical keys must not be empty");
    }
    return String.join(LOGICAL_KEY_SEPARATOR, keys);
  }
}
