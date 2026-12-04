package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class MigrationDiscardFileService {

  private final PuMigrationService puMigrationService;
  private final ZipFileService zipFileService;
  private final Path tmpFolder;
  private final Path extractorOutputPath;

  public MigrationDiscardFileService(
    PuMigrationService puMigrationService,
    ZipFileService zipFileService,
    FoldersProperties foldersProperties,
    MigrationTransferProperties transferProperties
  ) {
    this.puMigrationService = puMigrationService;
    this.zipFileService = zipFileService;
    this.tmpFolder = Path.of(foldersProperties.tmp()).toAbsolutePath().normalize();
    try {
      Files.createDirectories(tmpFolder);
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot create temporary discard folder " + tmpFolder, failure);
    }
    this.extractorOutputPath = Path.of(transferProperties.storage().extractorOutputPath())
      .toAbsolutePath()
      .normalize();
  }

  public List<Path> downloadDiscardFiles(MigrationFileExecution file) {
    String extractionId = file.getExtractionId();
    Long uploadId = file.getUploadId();
    if (extractionId == null || extractionId.isBlank()) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", "Extraction ID is required");
    }
    Path extractionDirectory = extractorOutputPath.resolve(extractionId).normalize();
    if (!extractionDirectory.startsWith(extractorOutputPath) || extractionDirectory.equals(extractorOutputPath)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Extraction ID is outside the configured output path");
    }
    Resource archive = puMigrationService.getMigrationErrors(uploadId);
    if (archive == null) {
      log.info("No discard archive available for upload {}", uploadId);
      return List.of();
    }

    Path discardDirectory = extractionDirectory.resolve("discards");
    try {
      Files.createDirectories(discardDirectory);
      Path archivePath = Files.createTempFile(tmpFolder, "discard-", ".zip");
      try {
        try (InputStream input = archive.getInputStream()) {
          Files.copy(input, archivePath, StandardCopyOption.REPLACE_EXISTING);
        }
        return zipFileService.unzip(archivePath, discardDirectory);
      } finally {
        deleteArchive(archivePath);
      }
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot process discard archive for upload " + uploadId, failure);
    }
  }

  private void deleteArchive(Path archivePath) {
    try {
      Files.deleteIfExists(archivePath);
    } catch (IOException failure) {
      log.error("Cannot remove temporary discard archive {}", archivePath, failure);
    }
  }
}
