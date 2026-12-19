package it.gov.pagopa.mypay2pu.orchestrator.exception;

public class MigrationOutcomeFailedException extends BaseBusinessException {

  public MigrationOutcomeFailedException(String code, String message) {
    super(code, message);
  }
}
