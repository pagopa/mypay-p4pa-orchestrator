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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
@Slf4j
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
      resolveDiscardFiles(file, details);
    }
  }

  public List<DiscardFile> retrieveDiscardFiles(UUID migrationId) {
    if (!migrationRepository.existsById(migrationId)) {
      throw new NotFoundException("MIGRATION_NOT_FOUND", "Migration does not exist: " + migrationId);
    }
    List<MigrationFileExecution> files =
      fileRepository.findAllByMigrationIdOrderByCreationDateAscIdAsc(migrationId);
    List<UUID> fileIds = files.stream().map(MigrationFileExecution::getId).toList();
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
    return result;
  }

  private List<DiscardFile> retrieveDiscardFiles(
    MigrationFileExecution file, List<MigrationFileExecutionDetail> details
  ) {
    Map<String, Resource> contents = resolveDiscardFiles(file, details);
    return details.stream().filter(detail -> contents.containsKey(detail.getDiscardFileName())).map(detail ->
      detailMapper.toDiscardFile(detail, file.getFileType(), contents.get(detail.getDiscardFileName()))).toList();
  }

  private Map<String, Resource> resolveDiscardFiles(
    MigrationFileExecution file, List<MigrationFileExecutionDetail> details
  ) {
    if (file.getUploadId() == null || file.getUploadId() <= 0) {
      throw invalidReference("Missing positive uploadId for file execution " + file.getId());
    }
    Set<String> names = new LinkedHashSet<>();
    for (MigrationFileExecutionDetail detail : details) {
      names.add(detail.getDiscardFileName());
    }
    Map<String, Resource> stored = sharedFolderService.findDiscardFiles(file, names);
    if (stored.size() != names.size()) {
      stored.putAll(downloadMissingDiscardFiles(file, names, stored.keySet()));
    }
    for (MigrationFileExecutionDetail detail : details) {
      if (!stored.containsKey(detail.getDiscardFileName())) {
        log.warn("Discard file {} for detail {} is missing from upload {}",
          detail.getDiscardFileName(), detail.getId(), file.getUploadId());
      }
    }
    return stored;
  }

  private Map<String, Resource> downloadMissingDiscardFiles(
    MigrationFileExecution file, Set<String> names, Set<String> storedNames
  ) {
    Path staging = sharedFolderService.createDiscardStagingDirectory();
    try {
      Path archive = staging.resolve("discards.zip");
      if (!puMigrationService.downloadMigrationErrors(file.getUploadId(), archive)) {
        log.warn("PU returned no discard archive for upload {}", file.getUploadId());
        return Map.of();
      }
      Map<String, Path> entries = zipFileService.extractEntries(new FileSystemResource(archive), staging.resolve("contents"));
      entries.keySet().removeIf(name -> !names.contains(name) || storedNames.contains(name));
      return sharedFolderService.saveDiscardFiles(file, entries);
    } finally {
      sharedFolderService.deleteDiscardStagingDirectory(staging);
    }
  }

  private boolean hasDiscardFile(MigrationFileExecutionDetail detail) {
    if (StringUtils.hasText(detail.getDiscardFileName())) {
      return true;
    }
    if (detail.getNumTotalRows() != null && detail.getNumCorrectlyImportedRows() != null
      && detail.getNumTotalRows() > detail.getNumCorrectlyImportedRows()) {
      log.warn("Missing discard file name for detail {} with rejected rows", detail.getId());
    }
    return false;
  }

  private InvalidValueException invalidReference(String message) {
    return new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", message);
  }

}
