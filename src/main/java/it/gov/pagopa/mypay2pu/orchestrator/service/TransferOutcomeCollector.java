package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.TransferOutcomePollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.exception.BaseBusinessException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferOutcomeValidator;
import it.gov.pagopa.pu.migration.dto.generated.UploadDetails;
import it.gov.pagopa.pu.migration.dto.generated.Uploads;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.FAILED;

/** Waits for one PU upload on the existing asynchronous DAG worker. */
@Service
@Slf4j
public class TransferOutcomeCollector {

  private final MigrationFileExecutionTransferOutcomeService transferOutcomeService;
  private final PuMigrationService puMigrationService;
  private final MigrationFileExecutionTransferOutcomeValidator validator;
  private final TransferOutcomePollingProperties properties;
  private final Clock clock;

  public TransferOutcomeCollector(
    MigrationFileExecutionTransferOutcomeService transferOutcomeService,
    PuMigrationService puMigrationService,
    MigrationFileExecutionTransferOutcomeValidator validator,
    TransferOutcomePollingProperties properties,
    @Qualifier("transferOutcomeClock") Clock clock
  ) {
    this.transferOutcomeService = transferOutcomeService;
    this.puMigrationService = puMigrationService;
    this.validator = validator;
    this.properties = properties;
    this.clock = clock;
  }

  public void collect(UUID migrationId, MigrationFileType fileType) {
    MigrationFileExecution file = transferOutcomeService.findRequiredByMigrationIdAndFileType(migrationId, fileType);
    if (validator.isCompleted(file)) {
      requireSuccessfulOutcome(file);
      return;
    }
    MigrationFileExecution outcome;
    try {
      validator.validatePolling(file);
      Instant deadline = file.getUploadCompletedAt().toInstant(ZoneOffset.UTC).plus(properties.statusTimeout());
      outcome = poll(file, deadline);
    } catch (RuntimeException failure) {
      recordFailure(file, failure);
      throw failure;
    }
    requireSuccessfulOutcome(outcome);
  }

  private MigrationFileExecution poll(MigrationFileExecution file, Instant deadline) {
    while (true) {
      checkDeadline(deadline, file);
      Uploads upload = puMigrationService.getMigrationUpload(file.getUploadId());
      checkDeadline(deadline, file);
      validator.validateUpload(file, upload);
      List<UploadDetails> details = upload.getStatus() == UploadsStatusEnum.PROCESSING
        || upload.getStatus() == UploadsStatusEnum.COMPLETED
        ? puMigrationService.getMigrationUploadDetails(file.getUploadId()) : List.of();
      checkDeadline(deadline, file);
      MigrationFileExecution updated = transferOutcomeService.recordTransferOutcome(file.getId(), upload, details);
      if (validator.isCompleted(updated)) {
        return updated;
      }
      Duration remaining = checkDeadline(deadline, file);
      Duration delay = remaining.compareTo(properties.statusPollInterval()) < 0
        ? remaining : properties.statusPollInterval();
      try {
        Thread.sleep(delay);
      } catch (InterruptedException failure) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(
          "Interrupted while collecting transfer outcome for upload " + file.getUploadId(), failure);
      }
    }
  }

  private Duration checkDeadline(Instant deadline, MigrationFileExecution file) {
    Duration remaining = Duration.between(clock.instant(), deadline);
    if (remaining.isNegative() || remaining.isZero()) {
      throw new IllegalStateException(
        "Timed out waiting for PU transfer outcome for upload " + file.getUploadId());
    }
    return remaining;
  }

  private void requireSuccessfulOutcome(MigrationFileExecution file) {
    if (file.getStatus() == FAILED) {
      ConflictException failure = new ConflictException(
        file.getUploadErrorCode() == null ? "TRANSFER_OUTCOME_PU_FAILED" : file.getUploadErrorCode(),
        file.getUploadErrorMsg() == null ? "PU transfer outcome failed for file " + file.getId() : file.getUploadErrorMsg()
      );
      log.error("Transfer outcome collection failed for file {} and upload {}", file.getId(), file.getUploadId(), failure);
      throw failure;
    }
  }

  private void recordFailure(MigrationFileExecution file, RuntimeException failure) {
    String errorCode = failure instanceof BaseBusinessException businessFailure
      ? businessFailure.getCode() : "TRANSFER_OUTCOME_ERROR";
    String errorMessage = StringUtils.hasText(failure.getMessage())
      ? failure.getMessage() : failure.getClass().getSimpleName();
    try {
      transferOutcomeService.markFailed(
        file.getId(), errorCode, errorMessage);
    } catch (RuntimeException persistenceFailure) {
      failure.addSuppressed(persistenceFailure);
    }
    log.error("Transfer outcome collection failed for file {} and upload {}", file.getId(), file.getUploadId(), failure);
  }
}
