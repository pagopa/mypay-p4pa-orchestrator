package it.gov.pagopa.mypay2pu.orchestrator.service.operations.organizations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.OrganizationsTransferDiscardDTO;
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
public class OrganizationsMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public OrganizationsMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                            MigrationFileExecutionExportService fileExecutionService,
                                                            ExtractionPollingProperties pollingProperties,
                                                            MigrationExecutionRepository executionRepository,
                                                            MigrationDiscardDetailService discardDetailService,
                                                            MigrationDiscardFileService discardFileService,
                                                            FileService fileService,
                                                            CsvService csvService) {
    super(MigrationFileType.ORGANIZATIONS, extractorService, fileExecutionService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Collects the IPA codes from all rejected organizations.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, OrganizationsTransferDiscardDTO.class, rows -> {
      processRows(rows, keys);
      return keys;
    });
  }

  private void processRows(Iterator<OrganizationsTransferDiscardDTO> rows, SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      keys.add(rows.next().getIpaCode());
    }
  }
}
