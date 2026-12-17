package it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositions;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.SingleRejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Iterator;

@Service
public class DebtPositionsMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public DebtPositionsMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                            MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                            ExtractionPollingProperties pollingProperties,
                                                            MigrationExecutionRepository executionRepository,
                                                            MigrationDiscardDetailService discardDetailService,
                                                            MigrationDiscardFileService discardFileService,
                                                            CsvService csvService) {
    super(MigrationFileType.DEBT_POSITIONS, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Maps rows to {@link it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTransferDiscardDTO} and collects their IUVs.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, DebtPositionsTransferDiscardDTO.class, rows -> {
      processRows(rows, keys);
      return keys;
    });
  }

  /**
   * Streams typed rows and collects their IUVs.
   *
   * @param rows discard rows to consume completely
   * @param keys consumer of each row's IUV
   */
  private void processRows(Iterator<DebtPositionsTransferDiscardDTO> rows, SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      DebtPositionsTransferDiscardDTO row = rows.next();
      keys.add(row.getIuv());
    }
  }
}
