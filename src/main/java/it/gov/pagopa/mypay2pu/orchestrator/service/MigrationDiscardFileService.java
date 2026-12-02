package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.DiscardFile;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationFileExecutionDetailMapper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class MigrationDiscardFileService {

  private final MigrationExecutionRepository migrationRepository;
  private final MigrationFileExecutionRepository fileRepository;
  private final MigrationFileExecutionDetailRepository detailRepository;
  private final PuMigrationService puMigrationService;
  private final ZipFileService zipFileService;
  private final MigrationFileExecutionDetailMapper detailMapper;
  private final MigrationToolkitSharedFolderService sharedFolderService;

  public void downloadDiscardFiles(MigrationFileExecution file) {
    List<MigrationFileExecutionDetail> details = detailRepository.findAllByMigrationFileExecutionId(file.getId())
      .stream().filter(this::hasDiscardFile).toList();
    if (!details.isEmpty()) {
      retrieveDiscardContents(file, details);
    }
  }

  public List<DiscardFile> retrieveDiscardFiles(UUID migrationId) {
    if (migrationId == null) {
      throw new InvalidValueException("INVALID_MIGRATION_REQUEST", "Source migrationId is required");
    }
    if (!migrationRepository.existsById(migrationId)) {
      throw new NotFoundException("MIGRATION_NOT_FOUND", "Migration does not exist: " + migrationId);
    }
    List<MigrationFileExecution> files =
      fileRepository.findAllByMigrationIdOrderByCreationDateAscIdAsc(migrationId);
    List<UUID> fileIds = files.stream().map(MigrationFileExecution::getId).toList();
    if (fileIds.isEmpty()) {
      throw noDiscardFiles(migrationId);
    }
    Map<UUID, List<MigrationFileExecutionDetail>> detailsByFileId =
      detailRepository.findAllByMigrationFileExecutionIdIn(fileIds).stream()
        .collect(Collectors.groupingBy(MigrationFileExecutionDetail::getMigrationFileExecutionId));
    List<DiscardFile> result = new ArrayList<>();
    for (MigrationFileExecution file : files) {
      List<MigrationFileExecutionDetail> discardDetails = detailsByFileId.getOrDefault(file.getId(), List.of())
        .stream().filter(this::hasDiscardFile).toList();
      if (!discardDetails.isEmpty()) {
        result.addAll(retrieveDiscardFiles(file, discardDetails));
      }
    }
    if (result.isEmpty()) {
      throw noDiscardFiles(migrationId);
    }
    return List.copyOf(result);
  }

  private List<DiscardFile> retrieveDiscardFiles(
    MigrationFileExecution file, List<MigrationFileExecutionDetail> details
  ) {
    Map<String, byte[]> contents = retrieveDiscardContents(file, details);
    return details.stream().map(detail ->
      detailMapper.toDiscardFile(detail, file.getFileType(), contents.get(detail.getDiscardFileName()))).toList();
  }

  private Map<String, byte[]> retrieveDiscardContents(
    MigrationFileExecution file, List<MigrationFileExecutionDetail> details
  ) {
    Set<String> names = validateDiscardReferences(file, details);
    Optional<Map<String, byte[]>> stored = sharedFolderService.findDiscardFiles(file, List.copyOf(names));
    if (stored.isPresent()) {
      return stored.get();
    }
    Resource archive = puMigrationService.getMigrationErrors(file.getUploadId());
    if (archive == null) {
      throw new NotFoundException("MIGRATION_DISCARD_FILES_NOT_FOUND",
        "PU returned no discard archive for upload " + file.getUploadId());
    }
    Map<String, byte[]> entries = zipFileService.readEntries(archive);
    validateDiscardEntries(file, details, entries);
    sharedFolderService.saveDiscardFiles(file, entries);
    return entries;
  }

  private Set<String> validateDiscardReferences(
    MigrationFileExecution file, List<MigrationFileExecutionDetail> details
  ) {
    if (file.getUploadId() == null || file.getUploadId() <= 0) {
      throw invalidReference("Missing positive uploadId for file execution " + file.getId());
    }
    Set<String> names = new LinkedHashSet<>();
    for (MigrationFileExecutionDetail detail : details) {
      if (!StringUtils.hasText(detail.getIpaCode())) {
        throw invalidReference("Missing IPA code for discard detail " + detail.getId());
      }
      if (!names.add(detail.getDiscardFileName())) {
        throw invalidReference("Ambiguous discard file name for upload " + file.getUploadId()
          + ": " + detail.getDiscardFileName());
      }
    }
    return names;
  }

  private void validateDiscardEntries(
    MigrationFileExecution file, List<MigrationFileExecutionDetail> details, Map<String, byte[]> entries
  ) {
    for (MigrationFileExecutionDetail detail : details) {
      if (!entries.containsKey(detail.getDiscardFileName())) {
        throw new NotFoundException("MIGRATION_DISCARD_FILE_NOT_FOUND",
          "Discard file %s for detail %s is missing from upload %s"
            .formatted(detail.getDiscardFileName(), detail.getId(), file.getUploadId()));
      }
    }
    if (entries.size() != details.size()) {
      throw invalidReference("PU returned unreferenced discard files for upload " + file.getUploadId());
    }
  }

  private boolean hasDiscardFile(MigrationFileExecutionDetail detail) {
    if (StringUtils.hasText(detail.getDiscardFileName())) {
      return true;
    }
    if (detail.getNumTotalRows() != null && detail.getNumCorrectlyImportedRows() != null
      && detail.getNumTotalRows() > detail.getNumCorrectlyImportedRows()) {
      throw invalidReference("Missing discard file name for detail " + detail.getId());
    }
    return false;
  }

  private InvalidValueException invalidReference(String message) {
    return new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", message);
  }

  private NotFoundException noDiscardFiles(UUID migrationId) {
    return new NotFoundException("MIGRATION_DISCARD_FILES_NOT_FOUND",
      "No discard files are available for migration " + migrationId);
  }

}
