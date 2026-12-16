package it.gov.pagopa.mypay2pu.orchestrator.service.operations.assessmentsregistry;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.AssessmentsRegistryTransferDiscardDTO;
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
public class AssessmentsRegistryMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public AssessmentsRegistryMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                                  MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                                  ExtractionPollingProperties pollingProperties,
                                                                  MigrationExecutionRepository executionRepository,
                                                                  MigrationDiscardDetailService discardDetailService,
                                                                  MigrationDiscardFileService discardFileService,
                                                                  FileService fileService,
                                                                  CsvService csvService) {
    super(MigrationFileType.ASSESSMENTS_REGISTRY, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Collects assessment codes after verifying each row's organization IPA.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, AssessmentsRegistryTransferDiscardDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return keys;
    });
  }

  private void processRows(String ipaCode, Iterator<AssessmentsRegistryTransferDiscardDTO> rows,
                           SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      AssessmentsRegistryTransferDiscardDTO row = rows.next();
      validateRejectIpaCode(ipaCode, row.getOrganizationIpaCode());
      keys.add(row.getAssessmentCode());
    }
  }
}
