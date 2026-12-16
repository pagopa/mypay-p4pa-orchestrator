package it.gov.pagopa.mypay2pu.orchestrator.service.operations.treasurycsvcomplete;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.TreasuryCsvCompleteTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.PairedRejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Iterator;

@Service
public class TreasuryCsvCompleteMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public TreasuryCsvCompleteMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                                  MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                                  ExtractionPollingProperties pollingProperties,
                                                                  MigrationExecutionRepository executionRepository,
                                                                  MigrationDiscardDetailService discardDetailService,
                                                                  MigrationDiscardFileService discardFileService,
                                                                  FileService fileService,
                                                                  CsvService csvService) {
    super(MigrationFileType.TREASURY_CSV_COMPLETE, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Collects bill year/code pairs without deduplicating their components independently.
   */
  @Override
  protected PairedRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    PairedRejectLogicalKeyCollection keys = new PairedRejectLogicalKeyCollection();
    return csvService.readCsv(csv, TreasuryCsvCompleteTransferDiscardDTO.class, rows -> {
      processRows(rows, keys);
      return keys;
    });
  }

  private void processRows(Iterator<TreasuryCsvCompleteTransferDiscardDTO> rows, PairedRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      TreasuryCsvCompleteTransferDiscardDTO row = rows.next();
      keys.add(row.getBillYear(), row.getBillCode());
    }
  }
}
