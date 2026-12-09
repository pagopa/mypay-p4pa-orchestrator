package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.utils.RejectLogicalKeyFormatter;
import java.nio.file.Path;
import org.springframework.util.StringUtils;

/** Provides type-specific reject CSV readers without enabling reject exports yet. */
public abstract class AbstractMigrationExportRejectOnlyOperation extends AbstractMigrationExportOperation {

  protected AbstractMigrationExportRejectOnlyOperation(MigrationFileType fileType,
                                                       ExtractorService extractorService,
                                                       MigrationFileExecutionExportService exportService,
                                                       ExtractionPollingProperties pollingProperties) {
    super(fileType, extractorService, exportService, pollingProperties);
  }

  @Override
  public final void execute(MigrationRequestDto request) {
    if (request.getOrchestrationMode() == OrchestrationMode.REJECTS_ONLY) {
      // TODO: Find reject details, create atomic executions, resolve each logical key with
      // readRejectKeys, validate and build each request, then call super.execute for each
      // request and associate the source file with its execution.
      throw new InvalidValueException("REJECTS_ONLY_NOT_SUPPORTED", "Reject-only export is not yet supported");
    }
    super.execute(request);
  }

  /** Reads the identifiers for this file type from a reject CSV. */
  protected abstract void readRejectKeys(String ipaCode, Path csv, RejectLogicalKeyFormatter keys);

  /** Ensures a CSV row belongs to the selected IPA. */
  protected final void validateRejectIpaCode(String ipaCode, String rowIpa) {
    if (!StringUtils.hasText(rowIpa) || !ipaCode.equals(rowIpa.trim())) {
      throw new InvalidValueException("INVALID_REJECT_IPA", "Reject CSV IPA does not match " + ipaCode);
    }
  }
}
