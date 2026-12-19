package it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentnotification;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionTransferService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationOutcomeFinalizationService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationToolkitSharedFolderService;
import it.gov.pagopa.mypay2pu.orchestrator.service.TransferOutcomeCollector;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationTransferOperation;
import org.springframework.stereotype.Service;

@Service
public class PaymentNotificationMigrationTransferOperation extends AbstractMigrationTransferOperation {

  public PaymentNotificationMigrationTransferOperation(
    MigrationFileExecutionTransferService transferService,
    MigrationToolkitSharedFolderService archiveService,
    PuMigrationService puMigrationService,
    TransferOutcomeCollector transferOutcomeCollector,
    MigrationOutcomeFinalizationService outcomeFinalizationService
  ) {
    super(MigrationFileType.PAYMENT_NOTIFICATION, transferService, archiveService, puMigrationService,
      transferOutcomeCollector, outcomeFinalizationService);
  }
}
