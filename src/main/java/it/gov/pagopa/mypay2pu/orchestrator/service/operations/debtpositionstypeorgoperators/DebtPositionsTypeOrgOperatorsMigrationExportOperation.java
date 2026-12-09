package it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstypeorgoperators;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTypeOrgErrorHeaderDTO;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTypeOrgOperatorsErrorHeaderDTO;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.RejectLogicalKeyFormatter;
import java.nio.file.Path;
import java.util.Iterator;

import org.springframework.stereotype.Service;

@Service
public class DebtPositionsTypeOrgOperatorsMigrationExportOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public DebtPositionsTypeOrgOperatorsMigrationExportOperation(ExtractorService extractorService,
                                                               MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                               ExtractionPollingProperties pollingProperties,
                                                               CsvService csvService) {
    super(MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS, extractorService, migrationFileExecutionExportService, pollingProperties);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Maps rows to {@link DebtPositionsTypeOrgOperatorsErrorHeaderDTO} and collects their debt-position-type codes.
   */
  @Override
  protected void readRejectKeys(String ipaCode, Path csv, RejectLogicalKeyFormatter keys) {
    csvService.readCsv(csv, DebtPositionsTypeOrgOperatorsErrorHeaderDTO.class, rows -> {
      processRows(rows, keys);
      return null;
    });
  }

  /**
   * Consumes type codes.
   *
   * @param rows discard rows to consume completely
   * @param keys consumer of each row's code
   */
  private void processRows(Iterator<DebtPositionsTypeOrgOperatorsErrorHeaderDTO> rows, RejectLogicalKeyFormatter keys) {
    while (rows.hasNext()) {
      keys.add(rows.next().getDebtPositionTypeCode());
    }
  }
}
