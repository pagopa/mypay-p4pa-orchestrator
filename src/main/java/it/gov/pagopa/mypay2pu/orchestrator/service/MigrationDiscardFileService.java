package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@Slf4j
public class MigrationDiscardFileService {

  private final PuMigrationService puMigrationService;
  private final ZipFileService zipFileService;
  private final MigrationFileExecutionRepository fileRepository;
  private final Path tmpFolder;
  private final Path extractorOutputPath;

  public MigrationDiscardFileService(PuMigrationService puMigrationService,
                                     ZipFileService zipFileService,
                                     MigrationFileExecutionRepository fileRepository,
                                     FoldersProperties foldersProperties,
                                     MigrationTransferProperties transferProperties) {
    this.puMigrationService = puMigrationService;
    this.zipFileService = zipFileService;
    this.fileRepository = fileRepository;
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
    Path discardDirectory = resolveDiscardDirectory(file.getExtractionId());
    Long uploadId = file.getUploadId();
    Resource archive = puMigrationService.getMigrationErrors(uploadId);
    if (archive == null) {
      log.info("No discard archive available for upload {}", uploadId);
      return List.of();
    }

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

  /** Resolves a local discard CSV for its source detail. */
  public Path retrieveFile(MigrationFileExecutionDetail detail) {
    validateReference(detail);
    MigrationFileExecution file = fileRepository.findById(detail.getMigrationFileExecutionId())
      .orElseThrow(() -> new NotFoundException("MIGRATION_FILE_EXECUTION_NOT_FOUND",
        "Source file execution does not exist for detail " + detail.getId()));
    if (!StringUtils.hasText(file.getExtractionId())) {
      throw new NotFoundException("MIGRATION_DISCARD_EXTRACTION_NOT_FOUND",
        "Source file execution has no extraction ID for detail " + detail.getId());
    }
    log.debug("Retrieving discard file for detail {}", detail.getId());
    try {
      Path extraction = Path.of(file.getExtractionId());
      Path discard = Path.of(detail.getDiscardFileName());
      if (extraction.getRoot() != null || extraction.getNameCount() != 1
        || extraction.toString().equals(".") || extraction.toString().equals("..") || discard.getRoot() != null) {
        throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
          "Invalid discard reference for detail " + detail.getId());
      }
      Path discardDirectory = resolveDiscardDirectory(file.getExtractionId());
      Path discardFile = discardDirectory.resolve(discard).normalize();
      validateDiscardFile(detail, discardDirectory, discardFile);
      return discardFile;
    } catch (InvalidPathException failure) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Invalid discard path for detail " + detail.getId());
    } catch (NoSuchFileException failure) {
      throw new NotFoundException("MIGRATION_DISCARD_FILE_NOT_FOUND",
        "Local discard file does not exist for detail " + detail.getId());
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot resolve discard file for detail " + detail.getId(), failure);
    }
  }

  private Path resolveDiscardDirectory(String extractionId) {
    if (!StringUtils.hasText(extractionId)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", "Extraction ID is required");
    }
    Path extractionDirectory = extractorOutputPath.resolve(extractionId).normalize();
    if (!extractionDirectory.startsWith(extractorOutputPath) || extractionDirectory.equals(extractorOutputPath)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Extraction ID is outside the configured output path");
    }
    return extractionDirectory.resolve("discards");
  }

  private void validateReference(MigrationFileExecutionDetail detail) {
    if (detail == null) {
      throw new NotFoundException("MIGRATION_DISCARD_DETAIL_NOT_FOUND", "Discard detail does not exist");
    }
    if (detail.getMigrationFileExecutionId() == null) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Discard detail has no source file execution");
    }
    if (!StringUtils.hasText(detail.getDiscardFileName())) {
      throw new NotFoundException("MIGRATION_DISCARD_FILE_NOT_FOUND",
        "Missing discard reference for detail " + detail.getId());
    }
  }

  private void validateDiscardFile(MigrationFileExecutionDetail detail,
                                   Path discardDirectory,
                                   Path discardFile) throws IOException {
    if (!discardFile.startsWith(discardDirectory) || discardFile.equals(discardDirectory)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Discard file is outside its directory for detail " + detail.getId());
    }
    BasicFileAttributes attributes = Files.readAttributes(discardFile, BasicFileAttributes.class,
      LinkOption.NOFOLLOW_LINKS);
    if (!attributes.isRegularFile() || !Files.isReadable(discardFile)) {
      throw new InvalidFileException("Local discard file is not a readable regular file for detail " + detail.getId());
    }
    Path realOutput = extractorOutputPath.toRealPath();
    Path realExtractionDirectory = discardDirectory.getParent().toRealPath();
    Path realDiscardDirectory = discardDirectory.toRealPath();
    if (!realExtractionDirectory.startsWith(realOutput)
      || !realDiscardDirectory.startsWith(realExtractionDirectory)
      || !discardFile.toRealPath().startsWith(realDiscardDirectory)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Discard file resolves outside its directory for detail " + detail.getId());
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
