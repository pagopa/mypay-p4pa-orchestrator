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
import org.springframework.core.io.Resource;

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

    service.saveDiscardFiles(execution, Map.of("errors.csv", contentFile(content), "nested/second.csv", contentFile(secondContent)));

    assertArrayEquals(content, Files.readAllBytes(
      sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42").resolve("errors.csv")));
    Map<String, Resource> stored = service.findDiscardFiles(execution, List.of("errors.csv", "nested/second.csv"));
    assertEquals(2, stored.size());
    assertTrue(stored.values().stream().allMatch(Resource::isFile));
    assertArrayEquals(content, stored.get("errors.csv").getContentAsByteArray());
    assertArrayEquals(secondContent, stored.get("nested/second.csv").getContentAsByteArray());
  }

  @Test
  void givenMissingDiscardFileWhenFindDiscardFilesThenReturnsEmpty() {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));

    assertTrue(service.findDiscardFiles(discardExecution(MIGRATION_ID, 42L), List.of("errors.csv")).isEmpty());
  }

  @Test
  void givenPartialStoredSetWhenFindDiscardFilesThenReturnsAvailableFiles() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    service.saveDiscardFiles(execution, Map.of("errors.csv", contentFile(new byte[]{1})));

    Map<String, Resource> stored = service.findDiscardFiles(execution, List.of("errors.csv", "missing.csv"));
    assertEquals(1, stored.size());
    assertArrayEquals(new byte[]{1}, stored.get("errors.csv").getContentAsByteArray());
  }

  @Test
  void givenSameNameAcrossMigrationsAndUploadsWhenSaveDiscardFilesThenKeepsContentsSeparate() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution first = discardExecution(MIGRATION_ID, 42L);
    MigrationFileExecution otherUpload = discardExecution(MIGRATION_ID, 43L);
    MigrationFileExecution otherMigration = discardExecution(OTHER_MIGRATION_ID, 42L);
    service.saveDiscardFiles(first, Map.of("errors.csv", contentFile(new byte[]{1})));
    service.saveDiscardFiles(otherUpload, Map.of("errors.csv", contentFile(new byte[]{2})));
    service.saveDiscardFiles(otherMigration, Map.of("errors.csv", contentFile(new byte[]{3})));

    assertArrayEquals(new byte[]{1}, service.findDiscardFiles(first, List.of("errors.csv")).get("errors.csv").getContentAsByteArray());
    assertArrayEquals(new byte[]{2}, service.findDiscardFiles(otherUpload, List.of("errors.csv")).get("errors.csv").getContentAsByteArray());
    assertArrayEquals(new byte[]{3}, service.findDiscardFiles(otherMigration, List.of("errors.csv")).get("errors.csv").getContentAsByteArray());
  }

  @Test
  void givenExistingDiscardFileWhenSaveDiscardFilesThenReplacesWholeContentWithoutTemporaryFiles() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    service.saveDiscardFiles(execution, Map.of("errors.csv", contentFile(new byte[]{1, 2, 3})));

    service.saveDiscardFiles(execution, Map.of("errors.csv", contentFile(new byte[]{4})));

    assertArrayEquals(new byte[]{4}, service.findDiscardFiles(execution, List.of("errors.csv"))
      .get("errors.csv").getContentAsByteArray());
    try (Stream<Path> files = Files.list(
      sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42"))) {
      assertEquals(1L, files.count());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "../errors.csv", "folder/../../errors.csv", "."})
  void givenInvalidDiscardPathWhenSaveDiscardFilesThenRejectsPath(String fileName) throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    Map<String, Path> contents = Map.of(fileName, contentFile(new byte[]{1}));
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
    Map<String, Path> contents = Map.of("errors.csv", contentFile(new byte[]{1}));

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
    Map<String, Path> contents = Map.of("errors.csv", contentFile(new byte[]{1}));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.saveDiscardFiles(execution, contents));

    assertTrue(failure.getCause() instanceof IOException);
    assertTrue(Files.isDirectory(target));
    try (Stream<Path> files = Files.list(directory)) {
      assertEquals(1L, files.count());
    }
  }

  @Test
  void givenDirectoryAndStoredDiscardWhenFindDiscardFilesThenKeepsTheRegularFile() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    service.saveDiscardFiles(execution, Map.of("errors.csv", contentFile(new byte[]{1})));
    Files.createDirectory(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42")
      .resolve("directory.csv"));

    Map<String, Resource> stored = service.findDiscardFiles(execution, List.of("directory.csv", "errors.csv"));

    assertEquals(1, stored.size());
    assertTrue(stored.get("errors.csv").isFile());
    assertArrayEquals(new byte[]{1}, stored.get("errors.csv").getContentAsByteArray());
  }

  @Test
  void givenStoredDiscardWhenFindDiscardFilesThenReturnsLazyDiskResource() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    service.saveDiscardFiles(execution, Map.of("errors.csv", contentFile(new byte[]{1})));

    Resource stored = service.findDiscardFiles(execution, List.of("errors.csv")).get("errors.csv");
    Files.write(stored.getFile().toPath(), new byte[]{2, 3});

    assertTrue(stored.isFile());
    assertArrayEquals(new byte[]{2, 3}, stored.getContentAsByteArray());
  }

  @Test
  void givenDiscardFilesWhenSaveDiscardFilesThenReturnsPublishedFileResources() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = discardExecution(MIGRATION_ID, 42L);
    Path source = contentFile(new byte[]{1, 2, 3});

    Map<String, Resource> stored = service.saveDiscardFiles(execution, Map.of("nested/errors.csv", source));

    assertEquals(1, stored.size());
    Resource resource = stored.get("nested/errors.csv");
    Path target = sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42")
      .resolve("nested").resolve("errors.csv");
    assertTrue(resource.isFile());
    assertEquals(target, resource.getFile().toPath());
    Files.write(target, new byte[]{4, 5});
    assertArrayEquals(new byte[]{4, 5}, resource.getContentAsByteArray());
    assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(source));
  }

  @Test
  void givenPopulatedStagingWhenDeleteDiscardStagingDirectoryThenRemovesOnlyStaging() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Path staging = service.createDiscardStagingDirectory();
    Path nested = Files.createDirectories(staging.resolve("contents"));
    Files.writeString(nested.resolve("errors.csv"), "discard");
    Path otherFile = contentFile(new byte[]{1});

    service.deleteDiscardStagingDirectory(staging);

    assertFalse(Files.exists(staging));
    assertTrue(Files.exists(otherFile));
    assertTrue(Files.isDirectory(sharedFolder));
  }

  private Path contentFile(byte[] content) throws IOException {
    Path source = Files.createTempFile(sharedFolder, "source-", ".csv");
    return Files.write(source, content);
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
