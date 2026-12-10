package it.gov.pagopa.mypay2pu.orchestrator.service.rejectlogicalkey;

/** Result of reading the identifiers from a reject CSV. */
public interface RejectLogicalKeyCollection {
  boolean hasRows();
  String format();
}
