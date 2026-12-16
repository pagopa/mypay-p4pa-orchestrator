package it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentsreporting;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.RejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;

@Service
public class PaymentsReportingMyPayMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  public PaymentsReportingMyPayMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                                     MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                                     ExtractionPollingProperties pollingProperties,
                                                                     MigrationExecutionRepository executionRepository,
                                                                     MigrationDiscardDetailService discardDetailService,
                                                                     MigrationDiscardFileService discardFileService,
                                                                     FileService fileService) {
    super(MigrationFileType.PAYMENTS_REPORTING_MYPAY, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
  }

  /**
   * {@inheritDoc}
   *
   * @throws InvalidValueException always: the MyPay payment-report discard contract is not yet defined
   */
  @Override
  protected RejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    // TODO: define the payments reporting reject CSV contract.
    throw new InvalidValueException("REJECTS_ONLY_NOT_SUPPORTED",
      "PAYMENTS_REPORTING_MYPAY reject CSV mapping is not supported yet");
  }
}
