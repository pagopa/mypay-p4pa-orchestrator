package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationFileExecutionDetailMapper;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferOutcomeValidator;
import it.gov.pagopa.pu.migration.dto.generated.IngestionFlowFileStatus;
import it.gov.pagopa.pu.migration.dto.generated.UploadDetails;
import it.gov.pagopa.pu.migration.dto.generated.Uploads;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.COMPLETED;
import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.FAILED;
import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.WAITING_PU;
import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.WARNING;

/** Applies correlated PU snapshots in short transactions, without remote calls. */
@Service
public class MigrationFileExecutionTransferOutcomeService extends MigrationFileExecutionService {

  private static final String STATUS_UNKNOWN = "Status unknown";

  private final MigrationFileExecutionRepository fileRepository;
  private final MigrationFileExecutionDetailRepository detailRepository;
  private final MigrationFileExecutionDetailMapper detailMapper;
  private final MigrationFileExecutionTransferOutcomeValidator validator;

  public MigrationFileExecutionTransferOutcomeService(
    MigrationFileExecutionRepository fileRepository,
    MigrationFileExecutionDetailRepository detailRepository,
    MigrationFileExecutionDetailMapper detailMapper,
    MigrationFileExecutionTransferOutcomeValidator validator
  ) {
    super(fileRepository);
    this.fileRepository = fileRepository;
    this.detailRepository = detailRepository;
    this.detailMapper = detailMapper;
    this.validator = validator;
  }

  @Transactional
  public MigrationFileExecution recordTransferOutcome(
    UUID migrationFileExecutionId, Uploads upload, List<UploadDetails> uploadDetails
  ) {
    return recordTransferOutcome(migrationFileExecutionId, upload, uploadDetails, false);
  }

  @Transactional
  public MigrationFileExecution recordTransferOutcomeAtTimeout(
    UUID migrationFileExecutionId, Uploads upload, List<UploadDetails> uploadDetails
  ) {
    return recordTransferOutcome(migrationFileExecutionId, upload, uploadDetails, true);
  }

  private MigrationFileExecution recordTransferOutcome(
    UUID migrationFileExecutionId, Uploads upload, List<UploadDetails> uploadDetails,
    boolean timeoutReached
  ) {
    MigrationFileExecution file = findRequired(migrationFileExecutionId);
    validator.validateUpload(file, upload);
    List<UploadDetails> snapshot = uploadDetails == null ? List.of() : uploadDetails;
    validator.validateDetails(file.getUploadId(), snapshot);
    List<MigrationFileExecutionDetail> existing = detailRepository.findAllByMigrationFileExecutionId(migrationFileExecutionId);
    boolean isCompleted = validator.isCompleted(file);
    Map<Long, MigrationFileExecutionDetail> uploadDetailId2MigrationFileDetail =
      correlateDetails(snapshot, existing, file.getFileType());
    boolean missingExisting = snapshot.size() != existing.size();
    Set<String> snapshotFileNames = snapshot.stream().map(UploadDetails::getFileName).collect(Collectors.toSet());
    List<MigrationFileExecutionDetail> missingWaitingDetails =
      findMissingWaitingDetails(existing, snapshotFileNames, file.getFileType());
    boolean reconcileUnknownDetails =
      shouldReconcileUnknownDetails(upload, missingWaitingDetails, timeoutReached);
    boolean unknownDetailsReplay =
      isUnknownDetailsReplay(file, upload, existing, snapshot, snapshotFileNames, file.getFileType());
    MigrationFileExecutionStatus target = unknownDetailsReplay
      || (reconcileUnknownDetails && hasOnlySuccessfulTerminalDetails(snapshot))
      ? WARNING : resolveOutcome(upload, snapshot, missingExisting);

    if (isCompleted) {
      validator.validateTerminalReplay(file, upload, target, !missingExisting, unknownDetailsReplay);
      return file;
    }

    validator.validateRecordTransferOutcome(file, upload);
    snapshot.forEach(detail -> {
      MigrationFileExecutionDetail original = uploadDetailId2MigrationFileDetail.get(detail.getUploadDetailId());
      detailMapper.updateMigrationFileExecutionDetail(original, detail);
    });
    if (target == FAILED) {
      failWaitingDetails(existing);
    }
    if (reconcileUnknownDetails) {
      failUnknownDetails(missingWaitingDetails);
    }
    if (!existing.isEmpty() && (!snapshot.isEmpty() || target == FAILED || reconcileUnknownDetails)) {
      detailRepository.saveAll(existing);
    }
    file.setUploadStatus(upload.getStatus());
    file.setStatus(target);
    if (target == FAILED) {
      file.setUploadErrorCode("TRANSFER_OUTCOME_PU_FAILED");
      file.setUploadErrorMsg(puError(upload, snapshot));
    }
    return fileRepository.save(file);
  }

  @Transactional
  public MigrationFileExecution markFailed(UUID migrationFileExecutionId, String errorCode, String message) {
    MigrationFileExecution file = findRequired(migrationFileExecutionId);
    validator.validateMarkFailed(file);
    if (validator.isCompleted(file)) {
      return file;
    }
    List<MigrationFileExecutionDetail> details = detailRepository.findAllByMigrationFileExecutionId(migrationFileExecutionId);
    failWaitingDetails(details);
    if (!details.isEmpty()) {
      detailRepository.saveAll(details);
    }
    file.setStatus(FAILED);
    file.setUploadErrorCode(errorCode);
    file.setUploadErrorMsg(message);
    return fileRepository.save(file);
  }

  private Map<Long, MigrationFileExecutionDetail> correlateDetails(
    List<UploadDetails> snapshot,
    List<MigrationFileExecutionDetail> existing,
    MigrationFileType fileType
  ) {
    Map<String, MigrationFileExecutionDetail> fileName2MigrationFileDetail = existing.stream()
      .collect(Collectors.toMap(detail -> normalizeDetailFileName(detail.getFileName(), fileType), Function.identity()));
    return snapshot.stream().collect(Collectors.toMap(UploadDetails::getUploadDetailId, detail -> {
      MigrationFileExecutionDetail original = fileName2MigrationFileDetail.get(detail.getFileName());
      if (original == null) {
        throw new InvalidValueException("TRANSFER_OUTCOME_INVALID_RESPONSE",
          "PU returned a file not present in the export: " + detail.getFileName());
      }
      return original;
    }));
  }

  private String normalizeDetailFileName(String fileName, MigrationFileType fileType) {
    if (fileType == MigrationFileType.DEBT_POSITIONS) {
      return fileName.replaceFirst("-\\d+_\\d+\\.csv$", "-migration-2_0.csv");
    }
    return fileName;
  }

  private List<MigrationFileExecutionDetail> findMissingWaitingDetails(
    List<MigrationFileExecutionDetail> existing, Set<String> snapshotFileNames, MigrationFileType fileType
  ) {
    return existing.stream()
      .filter(detail -> detail.getStatus() == MigrationFileExecutionDetailStatus.WAITING_PU)
      .filter(detail -> !snapshotFileNames.contains(normalizeDetailFileName(detail.getFileName(), fileType)))
      .toList();
  }

  private boolean shouldReconcileUnknownDetails(
    Uploads upload, List<MigrationFileExecutionDetail> missingWaitingDetails, boolean timeoutReached
  ) {
    return timeoutReached
      && upload.getStatus() == UploadsStatusEnum.COMPLETED
      && !missingWaitingDetails.isEmpty();
  }

  private boolean isUnknownDetailsReplay(
    MigrationFileExecution file,
    Uploads upload,
    List<MigrationFileExecutionDetail> existing,
    List<UploadDetails> snapshot,
    Set<String> snapshotFileNames,
    MigrationFileType fileType
  ) {
    if (file.getStatus() != WARNING || upload.getStatus() != UploadsStatusEnum.COMPLETED
      || upload.getStatus() != file.getUploadStatus() || !hasOnlySuccessfulTerminalDetails(snapshot)) {
      return false;
    }
    return existing.stream()
      .filter(detail -> detail.getStatus() == MigrationFileExecutionDetailStatus.FAILED)
      .filter(detail -> STATUS_UNKNOWN.equals(detail.getErrorDescription()))
      .anyMatch(detail -> !snapshotFileNames.contains(normalizeDetailFileName(detail.getFileName(), fileType)));
  }

  private boolean hasOnlySuccessfulTerminalDetails(List<UploadDetails> details) {
    return details.stream().allMatch(detail ->
      detail.getStatus() == IngestionFlowFileStatus.COMPLETED
        || detail.getStatus() == IngestionFlowFileStatus.WARNING);
  }

  private void failUnknownDetails(List<MigrationFileExecutionDetail> details) {
    details.forEach(detail -> {
      detail.setStatus(MigrationFileExecutionDetailStatus.FAILED);
      detail.setErrorDescription(STATUS_UNKNOWN);
    });
  }

  private void failWaitingDetails(List<MigrationFileExecutionDetail> details) {
    details.stream().filter(detail -> detail.getStatus() == MigrationFileExecutionDetailStatus.WAITING_PU)
      .forEach(detail -> detail.setStatus(MigrationFileExecutionDetailStatus.FAILED));
  }

  private MigrationFileExecutionStatus resolveOutcome(Uploads upload,
                                                       List<UploadDetails> details,
                                                       boolean missingExisting) {
    if (hasPuFailure(upload, details)) {
      return FAILED;
    }
    if (!hasCompleteFileSnapshot(upload, details, missingExisting)) {
      return WAITING_PU;
    }
    long total = 0;
    long accepted = 0;
    for (UploadDetails detail : details) {
      long detailTotal = Objects.requireNonNullElse(detail.getNumTotalRows(), 0L);
      long detailAccepted = Objects.requireNonNullElse(detail.getNumCorrectlyImportedRows(), 0L);
      if (detail.getStatus() != IngestionFlowFileStatus.COMPLETED
        && detail.getStatus() != IngestionFlowFileStatus.WARNING) {
        return WAITING_PU;
      }
      total += detailTotal;
      accepted += detailAccepted;
    }
    if (accepted == total) {
      return COMPLETED;
    }
    return accepted == 0 ? FAILED : WARNING;
  }

  private boolean hasPuFailure(Uploads upload, List<UploadDetails> details) {
    return upload.getStatus() == UploadsStatusEnum.ERROR
      || (upload.getStatus() == UploadsStatusEnum.COMPLETED
        && details.stream().anyMatch(detail -> detail.getStatus() == IngestionFlowFileStatus.ERROR));
  }

  private boolean hasCompleteFileSnapshot(Uploads upload, List<UploadDetails> details, boolean missingExisting) {
    Integer expected = upload.getNumTotalFiles();
    Integer processed = upload.getNumCorrectlyProcessedFiles();
    return upload.getStatus() == UploadsStatusEnum.COMPLETED && !details.isEmpty()
      && !missingExisting && (expected == null || details.size() == expected)
      && (processed == null || details.size() == processed);
  }

  private String puError(Uploads upload, List<UploadDetails> details) {
    if (StringUtils.hasText(upload.getErrorDescription())) {
      return upload.getErrorDescription();
    }
    return details.stream().filter(detail -> detail.getStatus() == IngestionFlowFileStatus.ERROR)
      .map(UploadDetails::getErrorDescription).filter(StringUtils::hasText).findFirst()
      .orElse("PU processing failed or rejected all rows for upload " + upload.getUploadId());
  }
}
