package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class MigrationStatusResolver {

  private static final String INVALID_ROW_COUNTS = "TRANSFER_OUTCOME_INVALID_RESPONSE";
  private static final String PU_OUTCOME_FAILURE = "TRANSFER_OUTCOME_PU_FAILED";
  private static final Set<MigrationFileExecutionStatus> TERMINAL_FILE_STATUSES = Set.of(
    MigrationFileExecutionStatus.COMPLETED,
    MigrationFileExecutionStatus.WARNING,
    MigrationFileExecutionStatus.FAILED
  );
  private static final Set<MigrationFileExecutionDetailStatus> TERMINAL_DETAIL_STATUSES = Set.of(
    MigrationFileExecutionDetailStatus.COMPLETED,
    MigrationFileExecutionDetailStatus.PARTIAL,
    MigrationFileExecutionDetailStatus.FAILED
  );

  public MigrationExecutionStatus resolveTransferStatus(MigrationExecution execution, List<MigrationFileExecution> files) {
    if (execution.getAction() == MigrationAction.EXPORT) {
      return MigrationExecutionStatus.RUNNING;
    }
    if (execution.getStatus() == MigrationExecutionStatus.FAILED) {
      return MigrationExecutionStatus.FAILED;
    }
    if (!hasAllSelectedFiles(execution, files)
      || files.stream().anyMatch(file -> !TERMINAL_FILE_STATUSES.contains(file.getStatus()))) {
      return MigrationExecutionStatus.RUNNING;
    }
    if (files.stream().anyMatch(file -> file.getStatus() == MigrationFileExecutionStatus.FAILED)) {
      return MigrationExecutionStatus.FAILED;
    }
    return files.stream().anyMatch(file -> file.getStatus() == MigrationFileExecutionStatus.WARNING)
      ? MigrationExecutionStatus.WARNING : MigrationExecutionStatus.COMPLETED;
  }

  public MigrationFileExecutionStatus resolveTransferFileStatus(
    MigrationFileExecution file,
    List<MigrationFileExecutionDetail> details
  ) {
    if (hasTechnicalFailure(file)) {
      return MigrationFileExecutionStatus.FAILED;
    }
    MigrationFileExecutionStatus fileStatus = file.getStatus();
    if (!TERMINAL_FILE_STATUSES.contains(fileStatus)) {
      return file.getStatus();
    }
    if (file.getUploadStatus() != UploadsStatusEnum.COMPLETED || details.isEmpty()) {
      return waitingOrFailed(fileStatus);
    }

    return resolveCompleteDetails(fileStatus, details);
  }

  private MigrationFileExecutionStatus resolveCompleteDetails(
    MigrationFileExecutionStatus fileStatus,
    List<MigrationFileExecutionDetail> details
  ) {
    boolean hasWarning = false;
    for (MigrationFileExecutionDetail detail : details) {
      MigrationFileExecutionStatus detailOutcome = resolveDetailOutcome(fileStatus, detail);
      if (detailOutcome == MigrationFileExecutionStatus.FAILED) {
        return MigrationFileExecutionStatus.FAILED;
      }
      if (detailOutcome == MigrationFileExecutionStatus.WAITING_PU) {
        return MigrationFileExecutionStatus.WAITING_PU;
      }
      hasWarning |= detailOutcome == MigrationFileExecutionStatus.WARNING;
    }
    return hasWarning ? MigrationFileExecutionStatus.WARNING : MigrationFileExecutionStatus.COMPLETED;
  }

  private MigrationFileExecutionStatus resolveDetailOutcome(
    MigrationFileExecutionStatus fileStatus,
    MigrationFileExecutionDetail detail
  ) {
    MigrationFileExecutionDetailStatus detailStatus = detail.getStatus();
    if (detailStatus == MigrationFileExecutionDetailStatus.FAILED) {
      return MigrationFileExecutionStatus.FAILED;
    }
    if (!TERMINAL_DETAIL_STATUSES.contains(detailStatus)) {
      return waitingOrFailed(fileStatus);
    }

    Long total = detail.getNumTotalRows();
    Long accepted = detail.getNumCorrectlyImportedRows();
    if (total == null || accepted == null || total < 0 || accepted < 0 || accepted > total) {
      throw new InvalidValueException(
        INVALID_ROW_COUNTS,
        "Invalid row counts for transfer detail " + detail.getId()
      );
    }
    if (total > 0 && accepted == 0) {
      return MigrationFileExecutionStatus.FAILED;
    }
    return detailStatus == MigrationFileExecutionDetailStatus.PARTIAL || accepted < total
      ? MigrationFileExecutionStatus.WARNING : MigrationFileExecutionStatus.COMPLETED;
  }

  private MigrationFileExecutionStatus waitingOrFailed(MigrationFileExecutionStatus fileStatus) {
    return fileStatus == MigrationFileExecutionStatus.FAILED
      ? MigrationFileExecutionStatus.FAILED : MigrationFileExecutionStatus.WAITING_PU;
  }

  public boolean hasAllSelectedFiles(MigrationExecution execution, List<MigrationFileExecution> files) {
    Set<MigrationFileType> fileTypes = files.stream().map(MigrationFileExecution::getFileType).collect(Collectors.toSet());
    Set<MigrationFileType> selectedTypes = Set.copyOf(execution.getFileTypes());
    return !files.isEmpty() && selectedTypes.size() == execution.getFileTypes().size()
      && fileTypes.equals(selectedTypes);
  }

  public int countSuccessfulFileTypes(List<MigrationFileExecution> files) {
    return (int) files.stream()
      .collect(Collectors.groupingBy(MigrationFileExecution::getFileType))
      .values().stream()
      .filter(executions -> executions.stream().allMatch(this::isSuccessfulFile))
      .count();
  }

  public boolean isSuccessfulFile(MigrationFileExecution file) {
    return file.getStatus() == MigrationFileExecutionStatus.COMPLETED
      || file.getStatus() == MigrationFileExecutionStatus.WARNING;
  }

  private boolean hasTechnicalFailure(MigrationFileExecution file) {
    return StringUtils.hasText(file.getExtractionErrorCode())
      || file.getUploadStatus() == UploadsStatusEnum.ERROR
      || (StringUtils.hasText(file.getUploadErrorCode())
        && !PU_OUTCOME_FAILURE.equals(file.getUploadErrorCode()));
  }
}
