package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.ArchiveFile;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationFileExecutionDetailMapper;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionExportValidator;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists validated Export updates without modifying upload data.
 */
@Service
public class MigrationFileExecutionExportService extends MigrationFileExecutionService {

  private final MigrationFileExecutionExportValidator validator;
  private final MigrationFileExecutionDetailRepository detailRepository;
  private final MigrationFileExecutionDetailMapper detailMapper;

  public MigrationFileExecutionExportService(MigrationFileExecutionRepository migrationFileExecutionRepository,
                                             MigrationFileExecutionExportValidator validator,
                                             MigrationFileExecutionDetailRepository detailRepository,
                                             MigrationFileExecutionDetailMapper detailMapper) {
    super(migrationFileExecutionRepository);
    this.validator = validator;
    this.detailRepository = detailRepository;
    this.detailMapper = detailMapper;
  }

  /**
   * Starts export once and records the extraction start time.
   */
  public MigrationFileExecution markExporting(UUID fileExecutionId, LocalDateTime startedAt) {
    return update(fileExecutionId, fileExecution -> {
      validator.validateMarkExporting(fileExecution);
      fileExecution.setStatus(MigrationFileExecutionStatus.EXPORTING);
      fileExecution.setExtractionStartedAt(startedAt);
    });
  }

  /**
   * Records the accepted Extractor job ID without treating acceptance as completion.
   */
  public MigrationFileExecution recordExtractionAccepted(UUID fileExecutionId, String extractionId) {
    validator.validateAcceptedExtractionId(extractionId);
    return update(fileExecutionId, fileExecution -> {
      validator.validateRecordExtractionAccepted(fileExecution, extractionId);
      fileExecution.setExtractionId(extractionId);
    });
  }

  /**
   * Atomically records extracted file details and completion without duplicating an already exported result.
   * A successful extraction that generates no migration files completes the file execution without Transfer.
   */
  @Transactional
  public MigrationFileExecution markExported(UUID fileExecutionId,
                                            List<ArchiveFile> archives,
                                            LocalDateTime completedAt,
                                            String sourceFileName) {
    validator.validateArchiveFiles(archives);
    String filePath = archives.stream().map(archive -> archive.getName().trim()).collect(Collectors.joining(","));
    return update(fileExecutionId, fileExecution -> {
      List<MigrationFileExecutionDetail> details = fileExecution.getStatus() == MigrationFileExecutionStatus.EXPORTED
        ? List.of()
        : detailMapper.toMigrationFileExecutionDetails(fileExecution.getId(), archives);
      boolean hasMigrationFiles = fileExecution.getStatus() == MigrationFileExecutionStatus.EXPORTED || !details.isEmpty();
      if (hasMigrationFiles) {
        validator.validateMarkExported(fileExecution, filePath, completedAt);
      } else {
        validator.validateMarkCompleted(fileExecution, filePath, completedAt);
      }
      validateSourceFileName(fileExecutionId, fileExecution, sourceFileName);
      if (hasMigrationFiles && fileExecution.getStatus() != MigrationFileExecutionStatus.EXPORTED) {
        details.forEach(detail -> detail.setSourceFileName(sourceFileName));
        detailRepository.saveAll(details);
      }
      fileExecution.setStatus(hasMigrationFiles
        ? MigrationFileExecutionStatus.EXPORTED
        : MigrationFileExecutionStatus.COMPLETED);
      fileExecution.setFilePath(filePath);
      fileExecution.setExtractionCompletedAt(completedAt);
    });
  }

  private void validateSourceFileName(UUID fileExecutionId, MigrationFileExecution fileExecution, String sourceFileName) {
    if (sourceFileName != null && fileExecution.getStatus() == MigrationFileExecutionStatus.EXPORTED) {
      List<MigrationFileExecutionDetail> existing = detailRepository.findAllByMigrationFileExecutionId(fileExecutionId);
      if (existing.isEmpty() || existing.stream()
        .anyMatch(detail -> !Objects.equals(sourceFileName, detail.getSourceFileName()))) {
        throw new ConflictException("INVALID_MIGRATION_FILE_EXECUTION_TRANSITION",
          "Source file name does not match existing export details for " + fileExecutionId);
      }
    }
  }

  /**
   * Records extraction failure details, not Transfer or PU errors.
   */
  public MigrationFileExecution markExtractionFailed(UUID fileExecutionId,
                                                    String errorCode,
                                                    String errorMessage) {
    return update(fileExecutionId, fileExecution -> {
      validator.validateMarkExtractionFailed(fileExecution, errorCode, errorMessage);
      fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
      fileExecution.setExtractionErrorCode(errorCode);
      fileExecution.setExtractionErrorMsg(errorMessage);
    });
  }
}
