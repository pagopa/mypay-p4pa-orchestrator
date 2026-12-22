package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileEncryptionService;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Service
@Slf4j
public class MigrationToolkitSharedFolderService {

  private final Path extractorOutputPath;
  private final FileEncryptionService fileEncryptionService;

  public MigrationToolkitSharedFolderService(MigrationTransferProperties transferProperties,
                                             FileEncryptionService fileEncryptionService) {
    this.extractorOutputPath = Path.of(transferProperties.storage().extractorOutputPath())
      .toAbsolutePath()
      .normalize();
    if (!Files.isDirectory(extractorOutputPath)) {
      throw new InvalidValueException(
        "TRANSFER_SHARED_FOLDER_INVALID",
        "Extractor output path %s does not exist or is not a directory".formatted(extractorOutputPath)
      );
    }
    this.fileEncryptionService = fileEncryptionService;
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

    List<String> archives = Arrays.stream(filePath.split(","))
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

    Path archive = resolveArchive(fileExecution, archives.getFirst());
    return new FileSystemResource(archive);
  }

  public void cleanupDataArchive(Resource archive) {
    try {
      fileEncryptionService.deleteDecryptedFile(archive.getFile().toPath());
    } catch (IOException failure) {
      log.error("Cannot resolve decrypted archive for cleanup: {}", archive, failure);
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
    Path archivePath = fileEncryptionService.resolveStoredPath(extractionDirectory, archiveName).normalize();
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
    return fileEncryptionService.decryptFile(archivePath, extractionDirectory);
  }
}
