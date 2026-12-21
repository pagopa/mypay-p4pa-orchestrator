package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class MigrationStatusResolver {

  private static final Set<MigrationFileExecutionStatus> TERMINAL_FILE_STATUSES = Set.of(
    MigrationFileExecutionStatus.COMPLETED,
    MigrationFileExecutionStatus.WARNING,
    MigrationFileExecutionStatus.FAILED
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

  public boolean isTerminalFileStatus(MigrationFileExecutionStatus status) {
    return TERMINAL_FILE_STATUSES.contains(status);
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
}
