package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationFileExecutionDetailMapper;
import it.gov.pagopa.mypay2pu.orchestrator.utils.MigrationFileExecutionDetailStatusUtils;
import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferOutcomeValidator;
import it.gov.pagopa.pu.migration.dto.generated.UploadDetails;
import it.gov.pagopa.pu.migration.dto.generated.Uploads;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.FAILED;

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
  public TransferOutcomeRecordingResult recordTransferOutcome(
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
    boolean failedUploadWithoutDetails = upload.getStatus() == UploadsStatusEnum.ERROR && snapshot.isEmpty();
    if (isCompleted) {
      validator.validateTerminalReplay(file, upload, !missingExisting);
      return result(file, existing, false);
    }

    validator.validateRecordTransferOutcome(file, upload);
    if (failedUploadWithoutDetails) {
      markWaitingDetailsFailed(existing, upload.getErrorDescription());
    } else {
      snapshot.forEach(detail -> {
        MigrationFileExecutionDetail original = uploadDetailId2MigrationFileDetail.get(detail.getUploadDetailId());
        detailMapper.updateMigrationFileExecutionDetail(original, detail);
      });
    }
    file.setUploadStatus(upload.getStatus());
    if (!existing.isEmpty() && (failedUploadWithoutDetails || !snapshot.isEmpty())) {
      detailRepository.saveAll(existing);
    }
    return result(fileRepository.save(file), existing, failedUploadWithoutDetails);
  }

  public record TransferOutcomeRecordingResult(
    MigrationFileExecution fileExecution,
    boolean hasCompleteDetailOutcomes,
    boolean hasDiscardEvidence
  ) {}

  private TransferOutcomeRecordingResult result(
    MigrationFileExecution fileExecution,
    List<MigrationFileExecutionDetail> details,
    boolean completeWhenNoDetails
  ) {
    return new TransferOutcomeRecordingResult(
      fileExecution, completeWhenNoDetails || hasCompleteDetailOutcomes(details), hasDiscardEvidence(details));
  }

  private void markWaitingDetailsFailed(List<MigrationFileExecutionDetail> details, String errorDescription) {
    details.stream()
      .filter(detail -> detail.getStatus() == MigrationFileExecutionDetailStatus.WAITING_PU)
      .forEach(detail -> {
        detail.setStatus(MigrationFileExecutionDetailStatus.FAILED);
        detail.setErrorDescription(errorDescription);
      });
  }

  private boolean hasCompleteDetailOutcomes(List<MigrationFileExecutionDetail> details) {
    return !details.isEmpty()
      && details.stream().allMatch(detail -> MigrationFileExecutionDetailStatusUtils.isTerminal(detail.getStatus()));
  }

  public boolean hasDiscardEvidence(UUID migrationFileExecutionId) {
    return hasDiscardEvidence(detailRepository.findAllByMigrationFileExecutionId(migrationFileExecutionId));
  }

  private boolean hasDiscardEvidence(List<MigrationFileExecutionDetail> details) {
    return details.stream()
      .anyMatch(detail -> detail.getStatus() == MigrationFileExecutionDetailStatus.PARTIAL
        || detail.getStatus() == MigrationFileExecutionDetailStatus.FAILED
        || (detail.getNumTotalRows() != null
          && detail.getNumCorrectlyImportedRows() != null
          && detail.getNumCorrectlyImportedRows() < detail.getNumTotalRows()));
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
      String discardFileName = discardFile.getFileName().toString()
        .replace(AESUtils.CIPHER_EXTENSION, "");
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

}
