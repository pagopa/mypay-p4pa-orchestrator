package it.gov.pagopa.mypay2pu.orchestrator.service.operations.assessments;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.reject.AssessmentsErrorHeaderDTO;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.AbstractMigrationExportRejectOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.RejectLogicalKeyFormatter;
import java.nio.file.Path;
import java.util.Iterator;
import org.springframework.stereotype.Service;

@Service
public class AssessmentsMigrationExportOperation extends AbstractMigrationExportRejectOnlyOperation {

  private final CsvService csvService;

  public AssessmentsMigrationExportOperation(ExtractorService extractorService,
                                             MigrationFileExecutionExportService migrationFileExecutionExportService,
                                             ExtractionPollingProperties pollingProperties,
                                             CsvService csvService) {
    super(MigrationFileType.ASSESSMENTS, extractorService, migrationFileExecutionExportService, pollingProperties);
    this.csvService = csvService;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Collects assessment codes after verifying each row's organization IPA.
   */
  @Override
  protected void readRejectKeys(String ipaCode, Path csv, RejectLogicalKeyFormatter keys) {
    csvService.readCsv(csv, AssessmentsErrorHeaderDTO.class, rows -> {
      processRows(ipaCode, rows, keys);
      return null;
    });
  }

  private void processRows(String ipaCode, Iterator<AssessmentsErrorHeaderDTO> rows,
                           RejectLogicalKeyFormatter keys) {
    while (rows.hasNext()) {
      AssessmentsErrorHeaderDTO row = rows.next();
      validateRejectIpaCode(ipaCode, row.getOrganizationIpaCode());
      keys.add(row.getAssessmentCode());
    }
  }
}
