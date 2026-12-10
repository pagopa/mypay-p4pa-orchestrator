package it.gov.pagopa.mypay2pu.orchestrator.service.operations.organizations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.OrganizationsTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.KeylessRejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Iterator;

@Service
public class OrganizationsMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public OrganizationsMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                MigrationFileExecutionExportService fileExecutionService,
                                                ExtractionPollingProperties pollingProperties,
                                                CsvService csvService) {
    super(MigrationFileType.ORGANIZATIONS, extractorService, fileExecutionService, pollingProperties);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Signals every validated row without retaining its IPA as a logical key.
   */
  @Override
  protected KeylessRejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv) {
    KeylessRejectLogicalKeyCollection keys = new KeylessRejectLogicalKeyCollection();
    return csvService.readCsv(csv, OrganizationsTransferDiscardDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return keys;
    });
  }

  /**
   * Consumes organization rows and verifies that all belong to the selected IPA.
   *
   * @param ipaCode expected IPA
   * @param rows discard rows to consume completely
   * @param keys collector notified for every validated row, without an additional identifier
   */
  private void processRows(String ipaCode, Iterator<OrganizationsTransferDiscardDTO> rows, KeylessRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      String rowIpa = rows.next().getIpaCode();
      validateRejectIpaCode(ipaCode, rowIpa);
      keys.markRow();
    }
  }
}
