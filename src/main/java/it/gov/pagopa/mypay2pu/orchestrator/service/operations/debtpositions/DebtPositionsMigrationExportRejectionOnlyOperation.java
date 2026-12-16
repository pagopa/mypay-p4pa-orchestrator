package it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositions;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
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
public class DebtPositionsMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public DebtPositionsMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                            MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                            ExtractionPollingProperties pollingProperties,
                                                            MigrationExecutionRepository executionRepository,
                                                            MigrationDiscardDetailService discardDetailService,
                                                            MigrationDiscardFileService discardFileService,
                                                            FileService fileService,
                                                            CsvService csvService) {
    super(MigrationFileType.DEBT_POSITIONS, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Maps rows to {@link it.gov.pagopa.mypay2pu.orchestrator.dto.reject.DebtPositionsTransferDiscardDTO} and checks their IPA before collecting IUVs.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, DebtPositionsTransferDiscardDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return keys;
    });
  }

  /**
   * Streams typed rows after validating IPA membership.
   *
   * @param ipaCode expected IPA
   * @param rows discard rows to consume completely
   * @param keys consumer of each row's IUV
   * @throws InvalidValueException if a row IPA does not match
   */
  private void processRows(String ipaCode, Iterator<DebtPositionsTransferDiscardDTO> rows, SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      DebtPositionsTransferDiscardDTO row = rows.next();
      validateRejectIpaCode(ipaCode, row.getIpaCode());
      keys.add(row.getIuv());
    }
  }
}
