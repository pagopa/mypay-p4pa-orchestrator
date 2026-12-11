package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Finds separately traceable discard details from a previous migration. */
@Service
public class RejectDetailService {
  private static final EnumSet<MigrationFileExecutionStatus> FINAL_STATUSES = EnumSet.of(
    MigrationFileExecutionStatus.COMPLETED, MigrationFileExecutionStatus.WARNING, MigrationFileExecutionStatus.FAILED
  );

  private final MigrationFileExecutionRepository fileRepository;
  private final MigrationFileExecutionDetailRepository detailRepository;

  public RejectDetailService(MigrationFileExecutionRepository fileRepository,
                             MigrationFileExecutionDetailRepository detailRepository) {
    this.fileRepository = fileRepository;
    this.detailRepository = detailRepository;
  }

  /**
   * Finds PARTIAL details independently, in source execution and detail order.
   *
   * <p>FAILED details are excluded. A PARTIAL detail without the metadata required to locate
   * its discard file is an error, not an empty result.
   */
  public List<MigrationFileExecutionDetail> findRejectDetails(UUID parentMigrationId, MigrationFileType fileType) {
    List<MigrationFileExecutionDetail> rejects = new ArrayList<>();
    List<MigrationFileExecution> files =
      fileRepository.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(parentMigrationId, fileType);
    for (MigrationFileExecution file : files) {
      validateSource(file);
      List<MigrationFileExecutionDetail> details =
        detailRepository.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
          file.getId(), MigrationFileExecutionDetailStatus.PARTIAL);
      details.forEach(this::validateDetail);
      rejects.addAll(details);
    }
    return rejects;
  }

  private void validateSource(MigrationFileExecution file) {
    if (!FINAL_STATUSES.contains(file.getStatus())) {
      throw new InvalidValueException("REJECT_SOURCE_NOT_FINAL",
        "Source file execution %s is not final (status=%s)".formatted(file.getId(), file.getStatus()));
    }
  }

  private void validateDetail(MigrationFileExecutionDetail detail) {
    if (!StringUtils.hasText(detail.getDiscardFileName())) {
      throw new InvalidValueException("INVALID_REJECT_DETAIL",
        "Missing discard reference for reject detail %s".formatted(detail.getId()));
    }
  }
}
