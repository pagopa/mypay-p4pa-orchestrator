package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus.*;

/**
 * Recalculates file outcomes from persisted details after Transfer collection.
 * Files completed during extraction without an upload have no transfer details to finalize.
 */
@Service
public class MigrationOutcomeFinalizationService {

  private static final String INVALID_RESPONSE = "TRANSFER_OUTCOME_INVALID_RESPONSE";

  private final MigrationFileExecutionRepository fileRepository;
  private final MigrationFileExecutionDetailRepository detailRepository;

  public MigrationOutcomeFinalizationService(
    MigrationFileExecutionRepository fileRepository,
    MigrationFileExecutionDetailRepository detailRepository
  ) {
    this.fileRepository = fileRepository;
    this.detailRepository = detailRepository;
  }

  @Transactional
  public List<MigrationFileExecution> finalizeNode(UUID migrationId, MigrationFileType fileType) {
    List<MigrationFileExecution> files =
      fileRepository.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(migrationId, fileType);
    if (files.isEmpty()) {
      throw invalid("No transfer execution for " + migrationId + " and " + fileType);
    }

    for (MigrationFileExecution file : files) {
      finalizeFile(file);
    }
    return fileRepository.saveAll(files);
  }

  private void finalizeFile(MigrationFileExecution file) {
    List<MigrationFileExecutionDetail> details = detailRepository.findAllByMigrationFileExecutionId(file.getId());
    if (details.isEmpty()) {
      finalizeWithoutDetails(file);
      return;
    }

    MigrationFileExecutionStatus outcome = resolveOutcome(details);
    file.setStatus(resolveUploadErrorOutcome(file, outcome, details));
  }

  private void finalizeWithoutDetails(MigrationFileExecution file) {
    if (file.getUploadStatus() == UploadsStatusEnum.ERROR) {
      file.setStatus(MigrationFileExecutionStatus.FAILED);
    } else if (file.getStatus() != MigrationFileExecutionStatus.COMPLETED
      || file.getUploadId() != null
      || file.getExtractionCompletedAt() == null) {
      throw invalid("No transfer details for execution " + file.getId());
    }
  }

  private MigrationFileExecutionStatus resolveUploadErrorOutcome(
    MigrationFileExecution file,
    MigrationFileExecutionStatus outcome,
    List<MigrationFileExecutionDetail> details
  ) {
    if (file.getUploadStatus() != UploadsStatusEnum.ERROR) {
      return outcome;
    }
    if (outcome == MigrationFileExecutionStatus.WARNING || isTotalRejectionOutcome(details)) {
      file.setUploadStatus(UploadsStatusEnum.COMPLETED);
      return outcome;
    }
    return MigrationFileExecutionStatus.FAILED;
  }

  private boolean isTotalRejectionOutcome(List<MigrationFileExecutionDetail> details) {
    boolean hasFailedDetail = details.stream()
      .anyMatch(detail -> detail.getStatus() == FAILED);
    boolean hasTotalRejection = details.stream()
      .anyMatch(detail -> detail.getNumTotalRows() != null
        && detail.getNumTotalRows() > 0
        && detail.getNumCorrectlyImportedRows() != null
        && detail.getNumCorrectlyImportedRows() == 0);
    return !hasFailedDetail && hasTotalRejection;
  }

  private MigrationFileExecutionStatus resolveOutcome(List<MigrationFileExecutionDetail> details) {
    boolean hasWarning = false;
    for (MigrationFileExecutionDetail detail : details) {
      MigrationFileExecutionStatus detailOutcome = resolveDetail(detail);
      if (detailOutcome == MigrationFileExecutionStatus.FAILED) {
        return MigrationFileExecutionStatus.FAILED;
      }
      hasWarning |= detailOutcome == MigrationFileExecutionStatus.WARNING;
    }
    return hasWarning ? MigrationFileExecutionStatus.WARNING : MigrationFileExecutionStatus.COMPLETED;
  }

  private MigrationFileExecutionStatus resolveDetail(MigrationFileExecutionDetail detail) {
    if (detail.getStatus() == FAILED) {
      return MigrationFileExecutionStatus.FAILED;
    }
    if (detail.getStatus() != COMPLETED && detail.getStatus() != PARTIAL) {
      throw invalid("Cannot evaluate unfinished detail " + detail.getId());
    }

    Long total = detail.getNumTotalRows();
    Long accepted = detail.getNumCorrectlyImportedRows();
    if (total == null || accepted == null || total < 0 || accepted < 0 || accepted > total) {
      throw invalid("Invalid row counts for transfer detail " + detail.getId());
    }
    if (total > 0 && accepted == 0) {
      return MigrationFileExecutionStatus.FAILED;
    }
    return detail.getStatus() == PARTIAL || accepted < total
      ? MigrationFileExecutionStatus.WARNING : MigrationFileExecutionStatus.COMPLETED;
  }

  private InvalidValueException invalid(String message) {
    return new InvalidValueException(INVALID_RESPONSE, message);
  }
}
