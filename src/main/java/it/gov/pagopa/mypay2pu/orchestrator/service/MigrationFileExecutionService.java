package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Shares file execution lookup, creation and persistence across phase-specific services.
 */
public abstract class MigrationFileExecutionService {

  private final MigrationFileExecutionRepository migrationFileExecutionRepository;

  protected MigrationFileExecutionService(MigrationFileExecutionRepository migrationFileExecutionRepository) {
    this.migrationFileExecutionRepository = migrationFileExecutionRepository;
  }

  /**
   * Ensures a file execution exists for the parent migration and file type.
   * The migration ID does not imply that this file execution has already been created.
   * Existing executions are returned without resetting their status.
   */
  public MigrationFileExecution ensurePending(UUID migrationId, MigrationFileType fileType) {
    return migrationFileExecutionRepository.findByMigrationIdAndFileType(migrationId, fileType)
      .orElseGet(() -> createPending(migrationId, fileType));
  }

  /**
   * Creates a new execution even when the migration already has executions of this file type.
   * The caller is responsible for retaining the association with its source.
   */
  public MigrationFileExecution createPending(UUID migrationId, MigrationFileType fileType) {
    return migrationFileExecutionRepository.save(MigrationFileExecution.builder()
      .migrationId(migrationId)
      .fileType(fileType)
      .status(MigrationFileExecutionStatus.PENDING)
      .build());
  }

  /** Loads the current record and saves only after the supplied validated update succeeds. */
  protected final MigrationFileExecution update(UUID fileId, Consumer<MigrationFileExecution> transition) {
    MigrationFileExecution fileExecution = findRequired(fileId);
    transition.accept(fileExecution);
    return migrationFileExecutionRepository.save(fileExecution);
  }

  public List<MigrationFileExecution> findRequiredByMigrationIdAndFileType(UUID migrationId, MigrationFileType fileType) {
    List<MigrationFileExecution> executions = findByMigrationIdAndFileType(migrationId, fileType);
    if (executions.isEmpty()) {
      throw new NotFoundException(
        "MIGRATION_FILE_EXECUTION_NOT_FOUND",
        "File execution does not exist for migration %s and file type %s".formatted(migrationId, fileType)
      );
    }
    return executions;
  }

  public List<MigrationFileExecution> findByMigrationIdAndFileType(UUID migrationId, MigrationFileType fileType) {
    return migrationFileExecutionRepository.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(migrationId, fileType);
  }

  protected final MigrationFileExecution findRequired(UUID fileId) {
    return migrationFileExecutionRepository.findById(fileId)
      .orElseThrow(() -> new NotFoundException(
        "MIGRATION_FILE_EXECUTION_NOT_FOUND", "File execution does not exist: " + fileId
      ));
  }
}
