package it.gov.pagopa.mypay2pu.orchestrator.exception;

public class IllegalStateBusinessException extends BaseBusinessException {

  public IllegalStateBusinessException(String code, String message) {
    super(code, message);
  }
}
