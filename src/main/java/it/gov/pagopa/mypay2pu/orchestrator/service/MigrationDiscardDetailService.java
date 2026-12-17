package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferOutcomeValidator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Finds separately traceable discard details from a previous migration. */
@Service
public class MigrationDiscardDetailService {
  private final MigrationFileExecutionRepository migrationFileExecutionRepository;
  private final MigrationFileExecutionDetailRepository detailRepository;
  private final MigrationFileExecutionTransferOutcomeValidator sourceValidator;

  public MigrationDiscardDetailService(MigrationFileExecutionRepository migrationFileExecutionRepository,
                                       MigrationFileExecutionDetailRepository detailRepository,
                                       MigrationFileExecutionTransferOutcomeValidator sourceValidator) {
    this.migrationFileExecutionRepository = migrationFileExecutionRepository;
    this.detailRepository = detailRepository;
    this.sourceValidator = sourceValidator;
  }

  /** Finds source executions in creation order. */
  public List<MigrationFileExecution> findSourceExecutions(UUID parentMigrationId, MigrationFileType fileType) {
    return migrationFileExecutionRepository.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(parentMigrationId, fileType);
  }

  /**
   * Finds PARTIAL details for a source execution in creation order.
   *
   * <p>FAILED details are excluded. A PARTIAL detail without the metadata required to locate
   * its discard file or with an IPA absent from its file name is an error, not an empty result.
   */
  public List<MigrationFileExecutionDetail> findDiscardDetails(MigrationFileExecution file) {
    validateSource(file);
    List<MigrationFileExecutionDetail> details =
      detailRepository.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
        file.getId(), MigrationFileExecutionDetailStatus.PARTIAL);
    details.forEach(this::validateDetail);
    return details;
  }

  private void validateSource(MigrationFileExecution file) {
    if (!sourceValidator.isCompleted(file)) {
      throw new InvalidValueException("MIGRATION_DISCARD_SOURCE_NOT_FINAL",
        "Source file execution %s is not final (status=%s)".formatted(file.getId(), file.getStatus()));
    }
  }

  private void validateDetail(MigrationFileExecutionDetail detail) {
    if (!StringUtils.hasText(detail.getDiscardFileName())) {
      throw new NotFoundException("MIGRATION_DISCARD_FILE_NOT_FOUND",
        "Missing discard reference for detail %s".formatted(detail.getId()));
    }
    if (!StringUtils.hasText(detail.getIpaCode()) || !detail.getDiscardFileName().contains(detail.getIpaCode())) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Discard file name does not contain a valid IPA for detail %s".formatted(detail.getId()));
    }
  }
}
