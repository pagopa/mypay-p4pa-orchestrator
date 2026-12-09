package it.gov.pagopa.mypay2pu.orchestrator.service.operations.organizations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.OrganizationsErrorHeaderDTO;
import it.gov.pagopa.mypay2pu.orchestrator.utils.RejectLogicalKeyFormatter;
import java.nio.file.Path;
import java.util.Iterator;
import org.springframework.stereotype.Service;

@Service
public class OrganizationsMigrationExportOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public OrganizationsMigrationExportOperation(ExtractorService extractorService,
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
  protected void readRejectKeys(String ipaCode, Path csv, RejectLogicalKeyFormatter keys) {
    csvService.readCsv(csv, OrganizationsErrorHeaderDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return null;
    });
  }

  /**
   * Consumes organization rows and verifies that all belong to the selected IPA.
   *
   * @param ipaCode expected IPA
   * @param rows discard rows to consume completely
   * @param keys collector notified for every validated row, without an additional identifier
   * @throws it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException if a row IPA does not match
   */
  private void processRows(String ipaCode, Iterator<OrganizationsErrorHeaderDTO> rows, RejectLogicalKeyFormatter keys) {
    while (rows.hasNext()) {
      String rowIpa = rows.next().getIpaCode();
      validateRejectIpaCode(ipaCode, rowIpa);
      keys.markRow();
    }
  }
}
