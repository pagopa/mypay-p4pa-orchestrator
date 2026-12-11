package it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.StringJoiner;

import org.springframework.data.util.Pair;

/** Collects distinct key pairs without losing the alignment of their components. */
public final class PairedRejectLogicalKeyCollection extends RejectLogicalKeyCollection {
  private final Set<Pair<String, String>> pairs = new LinkedHashSet<>();

  public void add(String first, String second) {
    pairs.add(Pair.of(normalize(first), normalize(second)));
  }

  @Override
  public boolean hasRows() {
    return !pairs.isEmpty();
  }

  @Override
  public String format() {
    if (pairs.isEmpty()) {
      throw invalidKey("Reject logical keys must not be empty");
    }
    StringJoiner result = new StringJoiner(LOGICAL_KEY_SEPARATOR);
    for (Pair<String, String> pair : pairs) {
      result.add(pair.getFirst() + PAIR_COMPONENT_SEPARATOR + pair.getSecond());
    }
    return result.toString();
  }
}
