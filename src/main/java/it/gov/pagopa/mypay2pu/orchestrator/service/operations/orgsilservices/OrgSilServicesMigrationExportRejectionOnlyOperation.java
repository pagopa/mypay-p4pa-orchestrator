package it.gov.pagopa.mypay2pu.orchestrator.service.operations.orgsilservices;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.OrgSilServicesTransferDiscardDTO;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.KeylessRejectLogicalKeyCollection;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Iterator;

@Service
public class OrgSilServicesMigrationExportRejectionOnlyOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public OrgSilServicesMigrationExportRejectionOnlyOperation(ExtractorService extractorService,
                                                MigrationFileExecutionExportService migrationFileExecutionExportService,
                                                ExtractionPollingProperties pollingProperties,
                                                CsvService csvService) {
    super(MigrationFileType.ORG_SIL_SERVICES, extractorService, migrationFileExecutionExportService, pollingProperties);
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
    return csvService.readCsv(csv, OrgSilServicesTransferDiscardDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return keys;
    });
  }

  /**
   * Consumes SIL-service rows and verifies that all belong to the selected IPA.
   *
   * @param ipaCode expected IPA
   * @param rows discard rows to consume completely
   * @param keys collector notified for every validated row, without an additional identifier
   */
  private void processRows(String ipaCode, Iterator<OrgSilServicesTransferDiscardDTO> rows, KeylessRejectLogicalKeyCollection keys) {
    while (rows.hasNext()) {
      String rowIpa = rows.next().getIpaCode();
      validateRejectIpaCode(ipaCode, rowIpa);
      keys.markRow();
    }
  }
}
