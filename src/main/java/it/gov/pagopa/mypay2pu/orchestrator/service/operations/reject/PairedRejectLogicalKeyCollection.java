package it.gov.pagopa.mypay2pu.orchestrator.service.operations.reject;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.StringJoiner;

import it.gov.pagopa.mypay2pu.orchestrator.validation.RejectLogicalKeyValidator;
import org.springframework.data.util.Pair;

/** Collects distinct key pairs without losing the alignment of their components. */
public final class PairedRejectLogicalKeyCollection implements RejectLogicalKeyCollection {
  private final Set<Pair<String, String>> pairs = new LinkedHashSet<>();

  public void add(String first, String second) {
    pairs.add(Pair.of(RejectLogicalKeyValidator.normalize(first), RejectLogicalKeyValidator.normalize(second)));
  }

  @Override
  public boolean hasRows() {
    return !pairs.isEmpty();
  }

  @Override
  public String format() {
    if (pairs.isEmpty()) {
      throw RejectLogicalKeyValidator.invalidKey("Reject logical keys must not be empty");
    }
    StringJoiner first = new StringJoiner(",");
    StringJoiner second = new StringJoiner(",");
    for (Pair<String, String> pair : pairs) {
      first.add(pair.getFirst());
      second.add(pair.getSecond());
    }
    return first + "|" + second;
  }
}
