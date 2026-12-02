package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
public class MigrationToolkitSharedFolderService {

  private final Path extractorOutputPath;

  public MigrationToolkitSharedFolderService(MigrationTransferProperties transferProperties) {
    this.extractorOutputPath = Path.of(transferProperties.storage().extractorOutputPath())
      .toAbsolutePath()
      .normalize();
    if (!Files.isDirectory(extractorOutputPath)) {
      throw new InvalidValueException(
        "TRANSFER_SHARED_FOLDER_INVALID",
        "Extractor output path %s does not exist or is not a directory".formatted(extractorOutputPath)
      );
    }
  }

  public Resource getDataArchive(MigrationFileExecution fileExecution, MigrationFileType fileType) {
    String filePath = fileExecution.getFilePath();
    if (StringUtils.isBlank(filePath)) {
      throw new NotFoundException(
        "TRANSFER_ARCHIVE_NOT_FOUND",
        "No exported archive is available for migration %s and file type %s"
          .formatted(fileExecution.getMigrationId(), fileType)
      );
    }

    List<String> archives = List.of(filePath.split(",")).stream()
      .map(String::trim)
      .filter(name -> !name.isEmpty())
      .filter(name -> !name.toLowerCase(Locale.ROOT).endsWith(".errors.zip"))
      .toList();
    if (archives.isEmpty()) {
      throw new NotFoundException(
        "TRANSFER_ARCHIVE_NOT_FOUND",
        "No data archive is available for migration %s and file type %s"
          .formatted(fileExecution.getMigrationId(), fileType)
      );
    }
    if (archives.size() != 1) {
      throw new InvalidValueException(
        "TRANSFER_MULTIPLE_ARCHIVES_NOT_SUPPORTED",
        "Expected one data archive for migration %s and file type %s, found %d"
          .formatted(fileExecution.getMigrationId(), fileType, archives.size())
      );
    }

    return new FileSystemResource(resolveArchive(fileExecution, archives.getFirst()));
  }

  public Optional<Map<String, byte[]>> findDiscardFiles(MigrationFileExecution fileExecution, List<String> fileNames) {
    Map<String, Path> paths = new LinkedHashMap<>();
    for (String fileName : fileNames) {
      paths.put(fileName, resolveDiscardFile(fileExecution, fileName));
    }
    if (paths.values().stream().anyMatch(path -> !Files.isRegularFile(path))) {
      return Optional.empty();
    }
    Map<String, byte[]> contents = new LinkedHashMap<>();
    try {
      for (Map.Entry<String, Path> entry : paths.entrySet()) {
        contents.put(entry.getKey(), Files.readAllBytes(entry.getValue()));
      }
    } catch (IOException failure) {
      throw new InvalidFileException("Error while reading stored discard files for upload "
        + fileExecution.getUploadId(), failure);
    }
    return Optional.of(contents);
  }

  public void saveDiscardFiles(MigrationFileExecution fileExecution, Map<String, byte[]> contents) {
    for (Map.Entry<String, byte[]> entry : contents.entrySet()) {
      Path target = resolveDiscardFile(fileExecution, entry.getKey());
      try {
        writeDiscardFile(target, entry.getValue());
      } catch (IOException failure) {
        throw new InvalidFileException("Error while saving discard file " + target, failure);
      }
    }
  }

  private Path resolveDiscardFile(MigrationFileExecution fileExecution, String fileName) {
    Path directory = extractorOutputPath.resolve("discards")
      .resolve(fileExecution.getMigrationId().toString()).resolve(fileExecution.getUploadId().toString());
    if (StringUtils.isBlank(fileName)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", "Discard file name is required");
    }
    Path target = directory.resolve(fileName).normalize();
    if (!target.startsWith(directory) || target.equals(directory)) {
      throw new InvalidValueException("MIGRATION_DISCARD_FILE_INVALID_REFERENCE",
        "Discard file is outside its upload directory: " + fileName);
    }
    return target;
  }

  private void writeDiscardFile(Path target, byte[] content) throws IOException {
    Files.createDirectories(target.getParent());
    Path temporaryFile = Files.createTempFile(target.getParent(), "discard-", ".tmp");
    try {
      Files.write(temporaryFile, content);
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

  private Path resolveArchive(MigrationFileExecution fileExecution, String archiveName) {
    MigrationFileType fileType = fileExecution.getFileType();
    String extractionId = fileExecution.getExtractionId();
    if (StringUtils.isBlank(extractionId)
      || extractionId.contains("/") || extractionId.contains("\\")
      || ".".equals(extractionId) || "..".equals(extractionId)) {
      throw new InvalidValueException(
        "TRANSFER_EXTRACTION_ID_INVALID",
        "A valid extraction ID is required to locate the archive for migration %s and file type %s"
          .formatted(fileExecution.getMigrationId(), fileType)
      );
    }

    Path extractionDirectory = extractorOutputPath.resolve(extractionId).normalize();
    Path archivePath = extractionDirectory.resolve(archiveName).normalize();
    boolean withinExpectedDirectory = extractionDirectory.startsWith(extractorOutputPath)
      && archivePath.startsWith(extractionDirectory);
    boolean regularFile = withinExpectedDirectory && Files.isRegularFile(archivePath);
    boolean readable = withinExpectedDirectory && Files.isReadable(archivePath);
    if (!withinExpectedDirectory || !regularFile || !readable) {
      throw new NotFoundException(
        "TRANSFER_ARCHIVE_NOT_FOUND",
        "Exported archive %s is missing or unreadable".formatted(archiveName)
      );
    }

    // TODO: Decrypt the archive here when encryption is enabled (follow-up PR).
    return archivePath;
  }
}
