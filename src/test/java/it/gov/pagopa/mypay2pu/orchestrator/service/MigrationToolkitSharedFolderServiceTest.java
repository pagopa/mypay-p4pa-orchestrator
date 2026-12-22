package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileEncryptionService;
import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationToolkitSharedFolderServiceTest {

  @TempDir
  private Path sharedFolder;

  @Test
  void givenExistingDirectoryWhenConstructThenSucceeds() {
    MigrationTransferProperties properties = properties(sharedFolder);

    assertDoesNotThrow(() -> service(properties, false));
  }

  @Test
  void givenMissingDirectoryWhenConstructThenThrowsInvalidValueException() {
    Path missingDirectory = sharedFolder.resolve("missing");
    MigrationTransferProperties properties = properties(missingDirectory);

    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> service(properties, false)
    );

    assertEquals("TRANSFER_SHARED_FOLDER_INVALID", exception.getCode());
    assertFalse(Files.exists(missingDirectory));
  }

  @Test
  void givenRegularFileWhenConstructThenThrowsInvalidValueException() throws IOException {
    Path file = Files.createFile(sharedFolder.resolve("file.zip"));
    MigrationTransferProperties properties = properties(file);

    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> service(properties, false)
    );

    assertEquals("TRANSFER_SHARED_FOLDER_INVALID", exception.getCode());
  }

  @Test
  void givenDataAndErrorsArchivesWhenGetDataArchiveThenReturnsOnlyDataArchive() throws IOException {
    MigrationToolkitSharedFolderService service = service(properties(sharedFolder), false);
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("data.zip,data.errors.zip");
    Path directory = Files.createDirectories(sharedFolder.resolve("extract-123"));
    Path archive = Files.createFile(directory.resolve("data.zip"));

    Resource prepared = service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS);
    assertEquals(archive, prepared.getFile().toPath());
    assertTrue(Files.exists(archive));
    service.cleanupDataArchive(prepared);
    assertTrue(Files.exists(archive));
  }

  @Test
  void givenOutsideArchiveWhenGetDataArchiveThenRejectsPath() {
    MigrationToolkitSharedFolderService service = service(properties(sharedFolder), false);
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("../../data.zip");

    assertThrows(it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException.class,
      () -> service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS));
  }

  @Test
  void givenCipherArchiveWhenGetDataArchiveThenReturnsDecryptedResource() throws IOException {
    MigrationToolkitSharedFolderService service = service(properties(sharedFolder), true);
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("data.zip,data.errors.zip");
    Path directory = Files.createDirectories(sharedFolder.resolve("extract-123"));
    Path archive = Files.writeString(directory.resolve("data.zip"), "archive content");
    Path cipher = AESUtils.encrypt("password", archive.toFile()).toPath();
    Files.delete(archive);

    Resource prepared = service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS);
    Path preparedPath = prepared.getFile().toPath();
    assertEquals("data.zip", preparedPath.getFileName().toString());
    assertEquals("archive content", Files.readString(preparedPath));
    assertTrue(Files.exists(cipher));
  }

  @Test
  void givenPlainArchiveWhenGetDataArchiveWithEncryptionThenRejectsIt() throws IOException {
    MigrationToolkitSharedFolderService service = service(properties(sharedFolder), true);
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("data.zip");
    Path directory = Files.createDirectories(sharedFolder.resolve("extract-123"));
    Files.createFile(directory.resolve("data.zip"));

    assertThrows(it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException.class,
      () -> service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS));
  }

  @Test
  void givenWrongPasswordWhenGetDataArchiveThenReadingFails() throws IOException {
    MigrationToolkitSharedFolderService service = service(properties(sharedFolder), true);
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("data.zip");
    Path directory = Files.createDirectories(sharedFolder.resolve("extract-123"));
    Path archive = Files.writeString(directory.resolve("data.zip"), "archive content");
    AESUtils.encrypt("wrong-password", archive.toFile());
    Files.delete(archive);
    assertThrows(IllegalStateException.class, () -> service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS));
    assertFalse(Files.exists(archive));
  }

  private MigrationToolkitSharedFolderService service(MigrationTransferProperties properties, boolean enabled) {
    FileEncryptionService encryption = new FileEncryptionService("password", enabled);
    return new MigrationToolkitSharedFolderService(properties, encryption);
  }

  private MigrationFileExecution execution(String extractionId) {
    return MigrationFileExecution.builder()
      .extractionId(extractionId)
      .fileType(MigrationFileType.ORGANIZATIONS)
      .build();
  }

  private MigrationTransferProperties properties(Path outputPath) {
    return new MigrationTransferProperties(
      new MigrationTransferProperties.Storage(outputPath.toString())
    );
  }

}
