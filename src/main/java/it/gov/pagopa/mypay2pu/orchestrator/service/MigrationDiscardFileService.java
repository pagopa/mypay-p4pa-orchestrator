package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipFile;

@Service
@RequiredArgsConstructor
@Slf4j
public class MigrationDiscardFileService {

  private final PuMigrationService puMigrationService;
  private final ZipFileService zipFileService;
  private final MigrationToolkitSharedFolderService sharedFolderService;

  public Map<String, Resource> downloadDiscardFiles(MigrationFileExecution file) {
    if (file.getUploadId() == null || file.getUploadId() <= 0) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Missing positive uploadId for file execution " + file.getId());
    }
    Resource archive;
    try {
      archive = puMigrationService.getMigrationErrors(file.getUploadId());
    } catch (HttpClientErrorException.NotFound missingArchive) {
      log.warn("PU returned no discard archive for upload {}", file.getUploadId());
      return Map.of();
    }
    if (archive == null) {
      log.warn("PU returned no discard archive for upload {}", file.getUploadId());
      return Map.of();
    }
    Path staging = sharedFolderService.createDiscardStagingDirectory();
    try {
      Path archivePath = staging.resolve("discards.zip");
      try (InputStream input = archive.getInputStream()) {
        if (Files.copy(input, archivePath) == 0) {
          log.warn("PU returned an empty discard archive for upload {}", file.getUploadId());
          return Map.of();
        }
      }
      return sharedFolderService.saveDiscardFiles(file, extractDiscardFiles(archivePath, staging.resolve("contents")));
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot download discard archive for upload " + file.getUploadId(), failure);
    } finally {
      sharedFolderService.deleteDiscardStagingDirectory(staging);
    }
  }

  private Map<String, Path> extractDiscardFiles(Path archivePath, Path contents) throws IOException {
    Map<String, Path> entries = new LinkedHashMap<>();
    for (Path entry : zipFileService.unzip(archivePath, contents)) {
      String name = contents.relativize(entry).toString().replace(File.separatorChar, '/');
      if (entries.putIfAbsent(name, entry) != null) {
        throw new InvalidFileException("Duplicate ZIP entry: " + name);
      }
    }
    if (entries.isEmpty()) {
      try (ZipFile zip = new ZipFile(archivePath.toFile())) {
        log.info("Discard archive {} contains no extractable files ({} ZIP entries)", archivePath, zip.size());
      }
    }
    return entries;
  }
}
