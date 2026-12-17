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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

  private static final String DISCARD_ARCHIVE_PREFIX = "ERROR-";
  private static final String DISCARD_ARCHIVE_SUFFIX = ".zip";
  private static final String INVALID_DISCARD_FILE = "TRANSFER_OUTCOME_INVALID_DISCARD_FILE";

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
    MigrationFileExecution file = findRequired(migrationFileExecutionId);
    validator.validateUpload(file, upload);
    List<UploadDetails> snapshot = uploadDetails == null ? List.of() : uploadDetails;
    validator.validateDetails(file.getUploadId(), snapshot);
    List<MigrationFileExecutionDetail> existing = detailRepository.findAllByMigrationFileExecutionId(migrationFileExecutionId);
    boolean isCompleted = validator.isCompleted(file);
    Map<Long, MigrationFileExecutionDetail> uploadDetailId2MigrationFileDetail =
      correlateDetails(snapshot, existing, file.getFileType());
    boolean missingExisting = snapshot.size() != existing.size();
    if (isCompleted) {
      validator.validateTerminalReplay(file, upload, file.getStatus(), !missingExisting);
      return file;
    }

    if (hasCompleteFileSnapshot(upload, snapshot, missingExisting)) {
      validator.validateFinalDetailCounts(snapshot);
    }
    MigrationFileExecutionStatus target = resolveOutcome(upload, snapshot, missingExisting);

    validator.validateRecordTransferOutcome(file, upload);
    snapshot.forEach(detail -> {
      MigrationFileExecutionDetail original = uploadDetailId2MigrationFileDetail.get(detail.getUploadDetailId());
      detailMapper.updateMigrationFileExecutionDetail(original, detail);
    });
    file.setUploadStatus(upload.getStatus());
    file.setStatus(target);
    isCompleted = validator.isCompleted(file);
    if (isCompleted) {
      updateWaitingDetails(existing);
    }
    if (!existing.isEmpty() && (!snapshot.isEmpty() || isCompleted)) {
      detailRepository.saveAll(existing);
    }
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
    file.setStatus(FAILED);
    updateWaitingDetails(details);
    if (!details.isEmpty()) {
      detailRepository.saveAll(details);
    }
    file.setUploadErrorCode(errorCode);
    file.setUploadErrorMsg(message);
    return fileRepository.save(file);
  }

  @Transactional
  public void recordDiscardFileNames(
    UUID migrationFileExecutionId,
    MigrationFileType fileType,
    List<Path> discardFiles
  ) {
    if (discardFiles.isEmpty()) {
      return;
    }

    List<MigrationFileExecutionDetail> details =
      detailRepository.findAllByMigrationFileExecutionId(migrationFileExecutionId);
    Map<String, MigrationFileExecutionDetail> detailsByFileName = indexDetailsByFileName(details, fileType);
    Map<UUID, String> discardFileNamesByDetailId = matchDiscardFiles(discardFiles, detailsByFileName);
    persistDiscardFileNames(details, discardFileNamesByDetailId);
  }

  private Map<String, MigrationFileExecutionDetail> indexDetailsByFileName(
    List<MigrationFileExecutionDetail> details,
    MigrationFileType fileType
  ) {
    Map<String, MigrationFileExecutionDetail> detailsByFileName = new HashMap<>();
    for (MigrationFileExecutionDetail detail : details) {
      String fileName = detail.getFileName();
      addFileNameMapping(detailsByFileName, removeFileExtension(fileName), detail);

      String normalizedFileName = normalizeDetailFileName(fileName, fileType);
      if (!normalizedFileName.equals(fileName)) {
        addFileNameMapping(detailsByFileName, removeFileExtension(normalizedFileName), detail);
      }
    }
    return detailsByFileName;
  }

  private Map<UUID, String> matchDiscardFiles(
    List<Path> discardFiles,
    Map<String, MigrationFileExecutionDetail> detailsByFileName
  ) {
    Map<UUID, String> discardFileNamesByDetailId = new HashMap<>();
    for (Path discardFile : discardFiles) {
      String discardFileName = discardFile.getFileName().toString();
      if (!discardFileName.startsWith(DISCARD_ARCHIVE_PREFIX)) {
        continue;
      }

      String originalFileName = removeFileExtension(extractOriginalFileName(discardFileName));
      MigrationFileExecutionDetail detail = detailsByFileName.get(originalFileName);
      if (detail == null) {
        throw new InvalidValueException(INVALID_DISCARD_FILE,
          "Discard archive does not match an exported file: " + discardFileName);
      }
      String previousDiscardFileName = discardFileNamesByDetailId.putIfAbsent(detail.getId(), discardFileName);
      if (previousDiscardFileName != null) {
        throw new InvalidValueException(INVALID_DISCARD_FILE,
          "Multiple discard archives match exported file " + detail.getFileName());
      }
    }
    return discardFileNamesByDetailId;
  }

  private String extractOriginalFileName(String discardFileName) {
    int originalFileNameEnd = discardFileName.length() - DISCARD_ARCHIVE_SUFFIX.length();
    if (!discardFileName.endsWith(DISCARD_ARCHIVE_SUFFIX)
      || originalFileNameEnd <= DISCARD_ARCHIVE_PREFIX.length()) {
      throw new InvalidValueException(INVALID_DISCARD_FILE,
        "Invalid discard archive name: " + discardFileName);
    }
    return discardFileName.substring(DISCARD_ARCHIVE_PREFIX.length(), originalFileNameEnd);
  }

  private String removeFileExtension(String fileName) {
    int extensionSeparator = fileName.lastIndexOf('.');
    return extensionSeparator < 0 ? fileName : fileName.substring(0, extensionSeparator);
  }

  private void persistDiscardFileNames(
    List<MigrationFileExecutionDetail> details,
    Map<UUID, String> discardFileNamesByDetailId
  ) {
    if (discardFileNamesByDetailId.isEmpty()) {
      return;
    }

    List<MigrationFileExecutionDetail> matchedDetails = new ArrayList<>();
    for (MigrationFileExecutionDetail detail : details) {
      String discardFileName = discardFileNamesByDetailId.get(detail.getId());
      if (discardFileName != null) {
        detail.setDiscardFileName(discardFileName);
        matchedDetails.add(detail);
      }
    }
    detailRepository.saveAll(matchedDetails);
  }

  private void addFileNameMapping(
    Map<String, MigrationFileExecutionDetail> fileName2Detail,
    String fileName,
    MigrationFileExecutionDetail detail
  ) {
    MigrationFileExecutionDetail previous = fileName2Detail.putIfAbsent(fileName, detail);
    if (previous != null && !previous.getId().equals(detail.getId())) {
      throw new InvalidValueException(INVALID_DISCARD_FILE,
        "Discard filename is ambiguous: " + fileName);
    }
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

  private void updateWaitingDetails(List<MigrationFileExecutionDetail> details) {
    details.stream().filter(detail -> detail.getStatus() == MigrationFileExecutionDetailStatus.WAITING_PU)
      .forEach(detail -> detail.setStatus(detail.getUploadDetailId() == null
        ? MigrationFileExecutionDetailStatus.MISSING_PU_DETAIL : MigrationFileExecutionDetailStatus.FAILED));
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
    boolean hasWarning = false;
    for (UploadDetails detail : details) {
      if (detail.getStatus() != IngestionFlowFileStatus.COMPLETED
        && detail.getStatus() != IngestionFlowFileStatus.WARNING) {
        return WAITING_PU;
      }

      long total = detail.getNumTotalRows();
      long accepted = detail.getNumCorrectlyImportedRows();
      if (total > 0 && accepted == 0) {
        return FAILED;
      }
      if (detail.getStatus() == IngestionFlowFileStatus.WARNING || accepted < total) {
        hasWarning = true;
      }
    }
    return hasWarning ? WARNING : COMPLETED;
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
