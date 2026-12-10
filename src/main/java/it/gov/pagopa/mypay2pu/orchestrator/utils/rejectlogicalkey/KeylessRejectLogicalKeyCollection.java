package it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey;

/**
 * Tracks whether an Organizations or OrgSilServices reject CSV contains validated rows.
 *
 * <p>Each file belongs to one IPA, already available in the upstream request and validated
 * by the reader against every row. No IPA collection or logical-key filter is needed:
 * the future reject-only flow will use that IPA to request extraction without a logical key.
 * Row presence distinguishes an empty CSV from one requiring extraction.
 */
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
