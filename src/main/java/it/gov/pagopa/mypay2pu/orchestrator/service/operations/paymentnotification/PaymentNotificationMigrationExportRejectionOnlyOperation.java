package it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentnotification;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.PaymentNotificationTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.reject.SingleRejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Iterator;

@Service
public class PaymentNotificationMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public PaymentNotificationMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                     MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                     ExtractionPollingProperties pollingProperties,
                                                     CsvService csvService) {
    super(MigrationFileType.PAYMENT_NOTIFICATION, extractorService, migrationFileExecutionExportService, pollingProperties);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Maps rows to {@link PaymentNotificationTransferDiscardDTO} and collects their IUDs.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, PaymentNotificationTransferDiscardDTO.class, rows -> {
      processRows(rows, keys);
      return keys;
    });
  }

  /**
   * Streams notification identifiers expected by Extractor.
   *
   * @param rows discard rows to consume completely
   * @param keys consumer of each row's IUD
   */
  private void processRows(Iterator<PaymentNotificationTransferDiscardDTO> rows, SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      keys.add(rows.next().getIud());
    }
  }
}
