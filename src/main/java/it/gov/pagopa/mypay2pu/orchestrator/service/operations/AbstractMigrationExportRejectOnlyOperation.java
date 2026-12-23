package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.utils.FileUtils;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.RejectLogicalKeyCollection;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.util.StringUtils;

/** Exports each discard file separately using its type-specific CSV reader. */
public abstract class AbstractMigrationExportRejectOnlyOperation extends AbstractMigrationExportOperation
  implements MigrationExportRejectsOnlyOperation {

  private final MigrationExecutionRepository executionRepository;
  private final MigrationDiscardDetailService discardDetailService;
  private final MigrationDiscardFileService discardFileService;

  protected AbstractMigrationExportRejectOnlyOperation(MigrationFileType fileType,
                                                       ExtractorService extractorService,
                                                       MigrationFileExecutionExportService exportService,
                                                       ExtractionPollingProperties pollingProperties,
                                                       MigrationExecutionRepository executionRepository,
                                                       MigrationDiscardDetailService discardDetailService,
                                                       MigrationDiscardFileService discardFileService) {
    super(fileType, extractorService, exportService, pollingProperties);
    this.executionRepository = executionRepository;
    this.discardDetailService = discardDetailService;
    this.discardFileService = discardFileService;
  }

  @Override
  public final void execute(MigrationRequestDto request) {
    UUID migrationId = Objects.requireNonNull(request.getMigrationId(),
      "Migration ID is required for REJECTS_ONLY export");
    MigrationExecution execution = executionRepository.findById(migrationId)
      .orElseThrow(() -> new NotFoundException("MIGRATION_EXECUTION_NOT_FOUND",
        "Migration execution does not exist: " + migrationId));
    discardDetailService.findSourceExecutions(execution.getParentExecutionId(), getMigrationFileType())
      .forEach(source -> exportDiscards(request, source));
  }

  private void exportDiscards(MigrationRequestDto request, MigrationFileExecution source) {
    List<Path> retrievedFiles = new ArrayList<>();
    try {
      List<MigrationFileExecutionDetail> details = discardDetailService.findDiscardDetails(source);
      details.forEach(detail -> exportDiscard(request, source, detail, retrievedFiles));
    } finally {
      retrievedFiles.stream().map(Path::getParent).distinct().forEach(FileUtils::deletePath);
    }
  }

  private void exportDiscard(MigrationRequestDto request, MigrationFileExecution source,
                             MigrationFileExecutionDetail detail, List<Path> retrievedFiles) {
    if (!StringUtils.hasText(detail.getFileName())) {
      throw new InvalidValueException("INVALID_REJECT_SOURCE_FILE",
        "Missing source file name for detail " + detail.getId());
    }
    List<Path> files = discardFileService.retrieveFile(source, detail);
    retrievedFiles.addAll(files);
    for (Path csv : files) {
      String ipaCode = detail.getIpaCode();
      String logicalKey = readRejectKeys(ipaCode, csv).format();
      MigrationRequestDto fileRequest = request.toBuilder()
        .ipaCodes(List.of(ipaCode))
        .logicalKey(logicalKey)
        .build();
      super.execute(fileRequest, detail.getFileName());
    }
  }

  /** Reads the identifiers for this file type from a reject CSV. */
  protected abstract RejectLogicalKeyCollection readRejectKeys(String ipaCode, Path csv);

  /** Ensures a CSV row belongs to the selected IPA. */
  protected final void validateRejectIpaCode(String ipaCode, String rowIpa) {
    if (!StringUtils.hasText(rowIpa) || !ipaCode.equals(rowIpa.trim())) {
      throw new InvalidValueException("INVALID_REJECT_IPA", "Reject CSV IPA does not match " + ipaCode);
    }
  }
}
