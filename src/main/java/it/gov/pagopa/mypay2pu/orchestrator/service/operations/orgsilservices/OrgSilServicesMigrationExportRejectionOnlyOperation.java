package it.gov.pagopa.mypay2pu.orchestrator.service.operations.orgsilservices;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.OrgSilServicesTransferDiscardDTO;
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
public class OrgSilServicesMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public OrgSilServicesMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                             MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                             ExtractionPollingProperties pollingProperties,
                                                             MigrationExecutionRepository executionRepository,
                                                             MigrationDiscardDetailService discardDetailService,
                                                             MigrationDiscardFileService discardFileService,
                                                             FileService fileService,
                                                             CsvService csvService) {
    super(MigrationFileType.ORG_SIL_SERVICES, extractorService, migrationFileExecutionExportService, pollingProperties,
      executionRepository, discardDetailService, discardFileService, fileService);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Collects application names for the selected IPA.
   */
  @Override
  protected SingleRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    SingleRejectLogicalKeyCollection keys = new SingleRejectLogicalKeyCollection();
    return csvService.readCsv(csv, OrgSilServicesTransferDiscardDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return keys;
    });
  }

  private void processRows(String ipaCode, Iterator<OrgSilServicesTransferDiscardDTO> rows, SingleRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      OrgSilServicesTransferDiscardDTO row = rows.next();
      validateRejectIpaCode(ipaCode, row.getIpaCode());
      keys.add(row.getApplicationName());
    }
  }
}
