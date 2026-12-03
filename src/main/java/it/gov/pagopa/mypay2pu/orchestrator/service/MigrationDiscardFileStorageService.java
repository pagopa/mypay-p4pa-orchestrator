package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

@Service
@Slf4j
public class MigrationDiscardFileStorageService {

  private final Path sharedFolder;
  private final ZipFileService zipFileService;

  public MigrationDiscardFileStorageService(
    MigrationTransferProperties properties, ZipFileService zipFileService
  ) {
    this.sharedFolder = Path.of(properties.storage().extractorOutputPath()).toAbsolutePath().normalize();
    this.zipFileService = zipFileService;
  }

  public List<Path> storeArchive(UUID migrationId, Long uploadId, Resource archive) {
    Path staging = createStagingDirectory();
    try {
      Path stagedArchive = staging.resolve("discards.zip");
      try (InputStream input = archive.getInputStream()) {
        Files.copy(input, stagedArchive);
      }
      if (Files.size(stagedArchive) == 0) {
        log.warn("PU returned an empty discard archive for upload {}", uploadId);
        return List.of();
      }
      Path stagedContents = staging.resolve("contents");
      List<Path> extracted = zipFileService.unzip(stagedArchive, stagedContents);
      if (extracted.isEmpty()) {
        throw new InvalidFileException("Discard archive contains no files for upload " + uploadId);
      }
      Path directory = sharedFolder.resolve("discards").resolve(migrationId.toString()).resolve(uploadId.toString());
      saveFile(stagedArchive, directory.resolve("discards.zip"));
      List<Path> stored = new ArrayList<>();
      for (Path source : extracted) {
        Path target = directory.resolve("contents").resolve(stagedContents.relativize(source));
        saveFile(source, target);
        stored.add(target);
      }
      return stored;
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot store discard archive for upload " + uploadId, failure);
    } finally {
      deleteStagingDirectory(staging);
    }
  }

  private Path createStagingDirectory() {
    try {
      return Files.createTempDirectory("migration-discards-");
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot create discard staging directory", failure);
    }
  }

  private void saveFile(Path source, Path target) throws IOException {
    // Keep shared-folder publication here so encryption can be introduced independently of download and unzip.
    Files.createDirectories(target.getParent());
    Path temporaryFile = Files.createTempFile(target.getParent(), "discard-", ".tmp");
    try {
      Files.copy(source, temporaryFile, StandardCopyOption.REPLACE_EXISTING);
      Files.move(temporaryFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException failure) {
      try {
        Files.deleteIfExists(temporaryFile);
      } catch (IOException cleanupFailure) {
        failure.addSuppressed(cleanupFailure);
      }
      throw failure;
    }
  }

  private void deleteStagingDirectory(Path staging) {
    try {
      FileSystemUtils.deleteRecursively(staging);
    } catch (IOException failure) {
      log.error("Cannot remove discard staging directory {}", staging, failure);
    }
  }
}
