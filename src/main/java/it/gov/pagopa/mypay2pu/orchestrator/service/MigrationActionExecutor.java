package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.exception.BaseBusinessException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.springframework.scheduling.annotation.Async;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Executes a migration action asynchronously and persists its terminal outcome. */
@Component
public class MigrationActionExecutor {

  private static final Set<MigrationAction> MIGRATION_ACTIONS_EXPORTING = EnumSet.of(
    MigrationAction.EXPORT,
    MigrationAction.COMPLETE
  );
  private static final Set<OrchestrationMode> ORCHESTRATION_MODES_EXPORTING = EnumSet.of(
    OrchestrationMode.FULL,
    OrchestrationMode.DELTA
  );

  private final MigrationFacadeService migrationFacadeService;
  private final MigrationExecutionRepository migrationExecutionRepository;
  private final MigrationFileExecutionRepository migrationFileExecutionRepository;
  private final MigrationFileExecutionDetailRepository migrationFileExecutionDetailRepository;
  private final MigrationStatusResolver migrationStatusResolver;

  public MigrationActionExecutor(MigrationFacadeService migrationFacadeService,
                                 MigrationExecutionRepository migrationExecutionRepository,
                                 MigrationFileExecutionRepository migrationFileExecutionRepository,
                                 MigrationFileExecutionDetailRepository migrationFileExecutionDetailRepository,
                                 MigrationStatusResolver migrationStatusResolver) {
    this.migrationFacadeService = migrationFacadeService;
    this.migrationExecutionRepository = migrationExecutionRepository;
    this.migrationFileExecutionRepository = migrationFileExecutionRepository;
    this.migrationFileExecutionDetailRepository = migrationFileExecutionDetailRepository;
    this.migrationStatusResolver = migrationStatusResolver;
  }

  @Async("orchestratorTaskExecutor")
  public CompletableFuture<Void> execute(MigrationRequestDto request, MigrationExecution execution) {
    request.setMigrationId(execution.getId());
    if (execution.getAction() == MigrationAction.TRANSFER) {
      request.setFileTypesToInclude(execution.getFileTypes());
    }
    LocalDateTime previousCheckpoint = execution.getLastSuccessfulExtractionAt();
    try {
      migrationFacadeService.execute(request);
      completeExecution(execution);
    } catch (RuntimeException failure) {
      failExecution(request, execution, previousCheckpoint, failure);
      throw failure;
    }
    return CompletableFuture.completedFuture(null);
  }

  private void completeExecution(MigrationExecution execution) {
    if (execution.getAction() == MigrationAction.EXPORT) {
      execution.setStatus(MigrationExecutionStatus.COMPLETED);
      execution.setFileTypeCountCompleted(execution.getFileTypes().size());
    } else {
      applyTransferOutcome(execution);
    }
    if (MIGRATION_ACTIONS_EXPORTING.contains(execution.getAction())
      && ORCHESTRATION_MODES_EXPORTING.contains(execution.getOrchestrationMode())
    ) {
      execution.setLastSuccessfulExtractionAt(execution.getDateTo());
    }
    execution.setErrorCode(null);
    execution.setErrorMsg(null);
    migrationExecutionRepository.save(execution);
  }

  private void failExecution(MigrationRequestDto request, MigrationExecution execution,
                             LocalDateTime previousCheckpoint, RuntimeException failure) {
    execution.setLastSuccessfulExtractionAt(previousCheckpoint);
    execution.setStatus(MigrationExecutionStatus.FAILED);
    execution.setErrorCode(failure instanceof BaseBusinessException businessException
      ? businessException.getCode()
      : request.getAction() + "_FAILED");
    execution.setErrorMsg(
      StringUtils.hasText(failure.getMessage()) ? failure.getMessage() : failure.getClass().getSimpleName()
    );
    if (execution.getAction() != MigrationAction.EXPORT) {
      try {
        execution.setFileTypeCountCompleted(migrationStatusResolver.countSuccessfulFileTypes(selectedFiles(execution)));
      } catch (DataAccessException counterFailure) {
        failure.addSuppressed(counterFailure);
      }
    }
    try {
      migrationExecutionRepository.save(execution);
    } catch (RuntimeException persistenceFailure) {
      failure.addSuppressed(persistenceFailure);
    }
  }

  private void applyTransferOutcome(MigrationExecution execution) {
    List<MigrationFileExecution> selected = selectedFiles(execution);
    recalculateFileExecutionStatuses(selected);
    execution.setFileTypeCountCompleted(migrationStatusResolver.countSuccessfulFileTypes(selected));
    for (MigrationFileExecution file : selected) {
      if (file.getStatus() == MigrationFileExecutionStatus.FAILED) {
        throw new ConflictException(
          StringUtils.hasText(file.getUploadErrorCode()) ? file.getUploadErrorCode() : "TRANSFER_OUTCOME_PU_FAILED",
          StringUtils.hasText(file.getUploadErrorMsg()) ? file.getUploadErrorMsg() : "PU transfer outcome failed");
      }
    }
    MigrationExecutionStatus status = migrationStatusResolver.resolveTransferStatus(execution, selected);
    if (status != MigrationExecutionStatus.COMPLETED && status != MigrationExecutionStatus.WARNING) {
      throw new IllegalStateException("Migration has missing or unsuccessful PU transfer outcome");
    }
    execution.setStatus(status);
  }

  private void recalculateFileExecutionStatuses(List<MigrationFileExecution> files) {
    List<UUID> fileExecutionIds = files.stream()
      .map(MigrationFileExecution::getId)
      .filter(Objects::nonNull)
      .toList();
    if (fileExecutionIds.isEmpty()) {
      return;
    }

    Map<UUID, List<MigrationFileExecutionDetail>> detailsByFileExecutionId =
      migrationFileExecutionDetailRepository.findAllByMigrationFileExecutionIdIn(fileExecutionIds).stream()
        .collect(Collectors.groupingBy(MigrationFileExecutionDetail::getMigrationFileExecutionId));
    List<MigrationFileExecution> changedFiles = new ArrayList<>();
    for (MigrationFileExecution file : files) {
      if (file.getId() == null) {
        continue;
      }
      MigrationFileExecutionStatus resolvedStatus = migrationStatusResolver.resolveTransferFileStatus(
        file, detailsByFileExecutionId.getOrDefault(file.getId(), List.of())
      );
      if (resolvedStatus != file.getStatus()) {
        file.setStatus(resolvedStatus);
        changedFiles.add(file);
      }
    }
    if (!changedFiles.isEmpty()) {
      migrationFileExecutionRepository.saveAll(changedFiles);
    }
  }

  private List<MigrationFileExecution> selectedFiles(MigrationExecution execution) {
    return migrationFileExecutionRepository.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId())
      .stream().filter(file -> execution.getFileTypes().contains(file.getFileType())).toList();
  }
}
