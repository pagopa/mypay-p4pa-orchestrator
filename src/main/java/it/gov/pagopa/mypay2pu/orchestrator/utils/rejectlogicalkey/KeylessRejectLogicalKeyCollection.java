package it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey;

/** Tracks validated reject rows selected by IPA rather than by a logical key. */
public final class KeylessRejectLogicalKeyCollection extends RejectLogicalKeyCollection {
  private boolean hasRows;

  public void markRow() {
    hasRows = true;
  }

  @Override
  public boolean hasRows() {
    return hasRows;
  }

  @Override
  public String format() {
    throw invalidKey("Reject logical keys must not be empty");
  }
}
