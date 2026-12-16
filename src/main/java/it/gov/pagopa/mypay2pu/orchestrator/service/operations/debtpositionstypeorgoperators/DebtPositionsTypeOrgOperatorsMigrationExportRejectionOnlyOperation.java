package it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstypeorgoperators;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTypeOrgOperatorsTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.SingleRejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Iterator;

@Service
public class DebtPositionsTypeOrgOperatorsMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public DebtPositionsTypeOrgOperatorsMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                                            MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                                            ExtractionPollingProperties pollingProperties,
                                                                            MigrationExecutionRepository executionRepository,
                                                                            MigrationDiscardDetailService discardDetailService,
                                                                            MigrationDiscardFileService discardFileService,
                                                                            FileService fileService,
                                                                            CsvService csvService) {
    super(MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Maps rows to {@link DebtPositionsTypeOrgOperatorsTransferDiscardDTO} and collects their debt-position-type codes.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, DebtPositionsTypeOrgOperatorsTransferDiscardDTO.class, rows -> {
      processRows(rows, keys);
      return keys;
    });
  }

  /**
   * Consumes type codes.
   *
   * @param rows discard rows to consume completely
   * @param keys consumer of each row's code
   */
  private void processRows(Iterator<DebtPositionsTypeOrgOperatorsTransferDiscardDTO> rows, SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      keys.add(rows.next().getDebtPositionTypeCode());
    }
  }
}
