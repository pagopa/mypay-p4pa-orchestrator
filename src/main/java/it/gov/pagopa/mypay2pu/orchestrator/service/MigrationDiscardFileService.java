package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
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
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;

@Service
@Slf4j
public class MigrationDiscardFileService {

  private final PuMigrationService puMigrationService;
  private final ZipFileService zipFileService;
  private final Path tmpFolder;
  private final Path extractorOutputPath;

  public MigrationDiscardFileService(PuMigrationService puMigrationService,
                                     ZipFileService zipFileService,
                                     FoldersProperties foldersProperties,
                                     MigrationTransferProperties transferProperties) {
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

  /** Extracts the discard archive into temporary storage for processing. */
  public List<Path> retrieveFile(MigrationFileExecution migrationFileExecution, MigrationFileExecutionDetail detail) {
    log.debug("Retrieving discard migrationFileExecution for detail {}", detail.getId());
    try {
      Path discardDirectory = resolveDiscardDirectory(migrationFileExecution.getExtractionId());
      Path discardZipFile = discardDirectory.resolve(detail.getDiscardFileName()).normalize();
      validateDiscardFile(detail, discardDirectory, discardZipFile);
      Path workingDirectory = Files.createTempDirectory(tmpFolder, detail.getIpaCode().concat("-extracted-"));
      return extractDiscardFiles(discardZipFile, workingDirectory);
    } catch (InvalidPathException failure) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Invalid discard path for detail " + detail.getId());
    } catch (NoSuchFileException failure) {
      throw new NotFoundException("MIGRATION_DISCARD_FILE_NOT_FOUND",
        "Local discard migrationFileExecution does not exist for detail " + detail.getId());
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot resolve discard migrationFileExecution for detail " + detail.getId(), failure);
    }
  }

  private List<Path> extractDiscardFiles(Path discardZipFile, Path workingDirectory) {
    try {
      List<Path> extractedFiles = zipFileService.unzip(discardZipFile, workingDirectory);
      if (extractedFiles.isEmpty()) {
        deleteTemporaryDirectory(workingDirectory);
      }
      return extractedFiles;
    } catch (RuntimeException failure) {
      deleteTemporaryDirectory(workingDirectory);
      throw failure;
    }
  }

  public void deletion(List<Path> pathsToDelete) {
    if (ObjectUtils.isEmpty(pathsToDelete)) {
      return;
    }

    Set<Path> temporaryDirectories = new HashSet<>();
    for (Path pathToDelete : pathsToDelete) {
      Path temporaryDirectory = resolveTemporaryDirectory(pathToDelete);
      if (temporaryDirectory == null) {
        deleteFile(pathToDelete);
      } else {
        temporaryDirectories.add(temporaryDirectory);
      }
    }
    temporaryDirectories.forEach(this::deleteTemporaryDirectory);
  }

  private Path resolveTemporaryDirectory(Path file) {
    Path normalizedFile = file.toAbsolutePath().normalize();
    if (!normalizedFile.startsWith(tmpFolder) || normalizedFile.equals(tmpFolder)) {
      return null;
    }
    Path directory = normalizedFile;
    while (directory.getParent() != null && !directory.getParent().equals(tmpFolder)) {
      directory = directory.getParent();
    }
    if (directory.getParent() == null || !directory.getParent().equals(tmpFolder)
      || !directory.getFileName().toString().contains("-extracted-")) {
      return null;
    }
    return directory;
  }

  private void deleteTemporaryDirectory(Path directory) {
    try (Stream<Path> paths = Files.walk(directory)) {
      for (Path path : paths.sorted(Comparator.comparingInt(Path::getNameCount).reversed()).toList()) {
        deleteFile(path);
      }
    } catch (IOException failure) {
      log.warn("Error occurred while cleaning temporary directory: {} {}", directory, failure.getMessage());
    }
  }

  private void deleteFile(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException failure) {
      log.warn("Error occurred while deleting file: {} {}", path, failure.getMessage());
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
