package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.BaseBusinessException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.IllegalStateBusinessException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionTransferService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationOutcomeFinalizationService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationToolkitSharedFolderService;
import it.gov.pagopa.mypay2pu.orchestrator.service.TransferOutcomeCollector;
import it.gov.pagopa.mypay2pu.orchestrator.utils.Constants;
import it.gov.pagopa.pu.migration.dto.generated.UploadMigrationFileResponseDTO;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.Resource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Executes the shared transfer lifecycle for a single migration file type.
 *
 * <p>Subclasses configure their file type and inherit archive validation, PU submission, and
 * persistence behavior, then delegate PU outcome collection before completing the operation.
 */
public abstract class AbstractMigrationTransferOperation implements MigrationTransferOperation {

  private static final String DEFAULT_TRANSFER_ERROR = "TRANSFER_FAILED";

  private final MigrationFileType fileType;
  private final MigrationFileExecutionTransferService transferService;
  private final MigrationToolkitSharedFolderService archiveService;
  private final PuMigrationService puMigrationService;
  private final TransferOutcomeCollector transferOutcomeCollector;
  private final MigrationOutcomeFinalizationService outcomeFinalizationService;

  protected AbstractMigrationTransferOperation(MigrationFileType fileType,
                                               MigrationFileExecutionTransferService transferService,
                                               MigrationToolkitSharedFolderService archiveService,
                                               PuMigrationService puMigrationService,
                                               TransferOutcomeCollector transferOutcomeCollector,
                                               MigrationOutcomeFinalizationService outcomeFinalizationService) {
    this.fileType = Objects.requireNonNull(fileType, "fileType");
    this.transferService = Objects.requireNonNull(transferService, "transferService");
    this.archiveService = Objects.requireNonNull(archiveService, "archiveService");
    this.puMigrationService = Objects.requireNonNull(puMigrationService, "puMigrationService");
    this.transferOutcomeCollector = Objects.requireNonNull(transferOutcomeCollector, "transferOutcomeCollector");
    this.outcomeFinalizationService = Objects.requireNonNull(outcomeFinalizationService, "outcomeFinalizationService");
  }

  @Override
  public final MigrationFileType getMigrationFileType() { return fileType; }

  /**
   * Uploads the exported archive once and waits for its PU outcome, resuming accepted uploads.
   *
   * @param request migration request containing its ID and requested IPA codes
   */
  @Override
  public final void execute(MigrationRequestDto request) {
    UUID migrationId = request.getMigrationId();
    List<MigrationFileExecution> fileExecutions = request.getOrchestrationMode() == OrchestrationMode.REJECTS_ONLY
      ? transferService.findByMigrationIdAndFileType(migrationId, fileType)
      : transferService.findRequiredByMigrationIdAndFileType(migrationId, fileType);
    if (request.getOrchestrationMode() == OrchestrationMode.REJECTS_ONLY && fileExecutions.isEmpty()) {
      return;
    }

    for (MigrationFileExecution fileExecution : fileExecutions) {
      MigrationFileExecutionStatus status = fileExecution.getStatus();
      switch (status) {
        case WAITING_PU, COMPLETED, WARNING -> transferOutcomeCollector.collect(fileExecution);
        case TRANSFERING -> throw new ConflictException(
          "INVALID_MIGRATION_FILE_EXECUTION_TRANSITION",
          "Transfer for migration %s and file type %s is already in progress"
            .formatted(migrationId, fileType)
        );
        case FAILED -> {
          if (fileExecution.getUploadId() == null || fileExecution.getUploadErrorCode() != null
            || fileExecution.getExtractionErrorCode() != null) {
            throw alreadyFailed(fileExecution);
          }
          transferOutcomeCollector.collect(fileExecution);
        }
        case EXPORTED -> {
          MigrationFileExecution acceptedFileExecution = uploadExportedFile(request, fileExecution);
          transferOutcomeCollector.collect(acceptedFileExecution);
        }
        default -> throw new ConflictException(
          "TRANSFER_FILE_NOT_READY",
          "File type %s for migration %s is not ready for transfer (status=%s)"
            .formatted(fileType, migrationId, fileExecution.getStatus())
        );
      }
    }

    for (MigrationFileExecution file : outcomeFinalizationService.finalizeNode(migrationId, fileType)) {
      if (file.getStatus() == MigrationFileExecutionStatus.FAILED) {
        throw new IllegalStateBusinessException(
          "TRANSFER_OUTCOME_DETAIL_FAILED",
          "Transfer details failed for execution " + file.getId() + " and upload " + file.getUploadId());
      }
    }
  }

  private MigrationFileExecution uploadExportedFile(MigrationRequestDto request, MigrationFileExecution fileExecution) {
    UUID migrationId = request.getMigrationId();
    UUID fileExecutionId = fileExecution.getId();
    Resource archive;
    try {
      archive = archiveService.getDataArchive(fileExecution, fileType);
    } catch (RuntimeException failure) {
      markTransferFailed(fileExecutionId, failure);
      throw failure;
    }

    try {
      transferService.markTransferring(fileExecutionId, LocalDateTime.now(Constants.ZONEID));
      try {
        UploadMigrationFileResponseDTO response = puMigrationService.uploadMigrationFile(
          fileType,
          archive
        );
        Long uploadId = response == null ? null : response.getUploadId();
        if (uploadId == null || uploadId <= 0) {
          throw new InvalidValueException(
            "TRANSFER_INVALID_UPLOAD_RESPONSE",
            "PU returned no valid upload ID for migration %s and file type %s".formatted(migrationId, fileType)
          );
        }
        return transferService.recordUploadAccepted(
          fileExecutionId,
          uploadId,
          UploadsStatusEnum.UPLOADED,
          LocalDateTime.now(Constants.ZONEID)
        );
      } catch (RuntimeException failure) {
        markTransferFailed(fileExecutionId, failure);
        throw failure;
      }
    } finally {
      archiveService.cleanupDataArchive(archive);
    }
  }

  private void markTransferFailed(UUID fileExecutionId, RuntimeException failure) {
    String errorCode = transferErrorCode(failure);
    String errorMessage = StringUtils.isBlank(failure.getMessage())
      ? failure.getClass().getSimpleName()
      : failure.getMessage();
    try {
      transferService.markTransferFailed(fileExecutionId, errorCode, errorMessage);
    } catch (RuntimeException persistenceFailure) {
      failure.addSuppressed(persistenceFailure);
    }
  }

  private String transferErrorCode(RuntimeException failure) {
    if (failure instanceof BaseBusinessException businessFailure) {
      return businessFailure.getCode();
    }
    return DEFAULT_TRANSFER_ERROR;
  }

  private ConflictException alreadyFailed(MigrationFileExecution fileExecution) {
    String errorCode = fileExecution.getUploadErrorCode();
    if (StringUtils.isBlank(errorCode)) {
      errorCode = fileExecution.getExtractionErrorCode();
    }
    if (StringUtils.isBlank(errorCode)) {
      errorCode = "TRANSFER_ALREADY_FAILED";
    }
    String errorMessage = fileExecution.getUploadErrorMsg();
    if (StringUtils.isBlank(errorMessage)) {
      errorMessage = fileExecution.getExtractionErrorMsg();
    }
    if (StringUtils.isBlank(errorMessage)) {
      errorMessage = "Transfer is already FAILED";
    }
    return new ConflictException(errorCode, errorMessage);
  }
}
