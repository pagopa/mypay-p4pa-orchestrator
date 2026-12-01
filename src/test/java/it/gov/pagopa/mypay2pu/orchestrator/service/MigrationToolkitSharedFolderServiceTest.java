package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationToolkitSharedFolderServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final UUID OTHER_MIGRATION_ID = UUID.fromString("f57ffb7a-90f7-4964-bb88-afd581284332");

  @TempDir
  private Path sharedFolder;

  @Test
  void givenExistingDirectoryWhenConstructThenSucceeds() {
    MigrationTransferProperties properties = properties(sharedFolder);

    assertDoesNotThrow(() -> new MigrationToolkitSharedFolderService(properties));
  }

  @Test
  void givenMissingDirectoryWhenConstructThenThrowsInvalidValueException() {
    Path missingDirectory = sharedFolder.resolve("missing");
    MigrationTransferProperties properties = properties(missingDirectory);

    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> new MigrationToolkitSharedFolderService(properties)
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
      () -> new MigrationToolkitSharedFolderService(properties)
    );

    assertEquals("TRANSFER_SHARED_FOLDER_INVALID", exception.getCode());
  }

  @Test
  void givenDataAndErrorsArchivesWhenGetDataArchiveThenReturnsOnlyDataArchive() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("data.zip,data.errors.zip");
    Path directory = Files.createDirectories(sharedFolder.resolve("extract-123"));
    Path archive = Files.createFile(directory.resolve("data.zip"));

    assertEquals(archive.toFile(), service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS).getFile());
  }

  @Test
  void givenOutsideArchiveWhenGetDataArchiveThenRejectsPath() {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = execution("extract-123");
    execution.setFilePath("../../data.zip");

    assertThrows(it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException.class,
      () -> service.getDataArchive(execution, MigrationFileType.ORGANIZATIONS));
  }

  @Test
  void givenDiscardFilesWhenSaveDiscardFilesThenPreservesContentAndLocation() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    byte[] content = "discard content".getBytes(StandardCharsets.UTF_8);
    byte[] secondContent = "second content".getBytes(StandardCharsets.UTF_8);

    service.saveDiscardFiles(execution, Map.of("errors.csv", content, "nested/second.csv", secondContent));

    assertArrayEquals(content, Files.readAllBytes(
      sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42").resolve("errors.csv")));
    Map<String, byte[]> stored = service.findDiscardFiles(execution, List.of("errors.csv", "nested/second.csv"))
      .orElseThrow();
    assertEquals(2, stored.size());
    assertArrayEquals(content, stored.get("errors.csv"));
    assertArrayEquals(secondContent, stored.get("nested/second.csv"));
  }

  @Test
  void givenMissingDiscardFileWhenFindDiscardFilesThenReturnsEmpty() {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));

    assertTrue(service.findDiscardFiles(discardExecution(MIGRATION_ID, 42L), List.of("errors.csv")).isEmpty());
  }

  @Test
  void givenPartialStoredSetWhenFindDiscardFilesThenReturnsEmpty() {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    service.saveDiscardFiles(execution, Map.of("errors.csv", new byte[]{1}));

    assertTrue(service.findDiscardFiles(execution, List.of("errors.csv", "missing.csv")).isEmpty());
  }

  @Test
  void givenSameNameAcrossMigrationsAndUploadsWhenSaveDiscardFilesThenKeepsContentsSeparate() {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution first = discardExecution(MIGRATION_ID, 42L);
    MigrationFileExecution otherUpload = discardExecution(MIGRATION_ID, 43L);
    MigrationFileExecution otherMigration = discardExecution(OTHER_MIGRATION_ID, 42L);
    service.saveDiscardFiles(first, Map.of("errors.csv", new byte[]{1}));
    service.saveDiscardFiles(otherUpload, Map.of("errors.csv", new byte[]{2}));
    service.saveDiscardFiles(otherMigration, Map.of("errors.csv", new byte[]{3}));

    assertArrayEquals(new byte[]{1}, service.findDiscardFiles(first, List.of("errors.csv")).orElseThrow().get("errors.csv"));
    assertArrayEquals(new byte[]{2}, service.findDiscardFiles(otherUpload, List.of("errors.csv")).orElseThrow().get("errors.csv"));
    assertArrayEquals(new byte[]{3}, service.findDiscardFiles(otherMigration, List.of("errors.csv")).orElseThrow().get("errors.csv"));
  }

  @Test
  void givenExistingDiscardFileWhenSaveDiscardFilesThenReplacesWholeContentWithoutTemporaryFiles() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    service.saveDiscardFiles(execution, Map.of("errors.csv", new byte[]{1, 2, 3}));

    service.saveDiscardFiles(execution, Map.of("errors.csv", new byte[]{4}));

    assertArrayEquals(new byte[]{4}, service.findDiscardFiles(execution, List.of("errors.csv"))
      .orElseThrow().get("errors.csv"));
    try (Stream<Path> files = Files.list(
      sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42"))) {
      assertEquals(1L, files.count());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "../errors.csv", "folder/../../errors.csv", "."})
  void givenInvalidDiscardPathWhenSaveDiscardFilesThenRejectsPath(String fileName) {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    Map<String, byte[]> contents = Map.of(fileName, new byte[]{1});
    List<String> fileNames = List.of(fileName);

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.saveDiscardFiles(execution, contents));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    assertThrows(InvalidValueException.class, () -> service.findDiscardFiles(execution, fileNames));
  }

  @Test
  void givenBlockedDiscardDirectoryWhenSaveDiscardFilesThenPreservesIoFailure() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Files.createFile(sharedFolder.resolve("discards"));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    Map<String, byte[]> contents = Map.of("errors.csv", new byte[]{1});

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.saveDiscardFiles(execution, contents));

    assertTrue(failure.getCause() instanceof IOException);
  }

  @Test
  void givenDirectoryAsDiscardTargetWhenSaveDiscardFilesThenRemovesTemporaryFileOnFailure() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    Path directory = sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42");
    Path target = Files.createDirectories(directory.resolve("errors.csv"));
    Map<String, byte[]> contents = Map.of("errors.csv", new byte[]{1});

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.saveDiscardFiles(execution, contents));

    assertTrue(failure.getCause() instanceof IOException);
    assertTrue(Files.isDirectory(target));
    try (Stream<Path> files = Files.list(directory)) {
      assertEquals(1L, files.count());
    }
  }

  private MigrationFileExecution discardExecution(UUID migrationId, Long uploadId) {
    return MigrationFileExecution.builder().migrationId(migrationId).uploadId(uploadId).build();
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
