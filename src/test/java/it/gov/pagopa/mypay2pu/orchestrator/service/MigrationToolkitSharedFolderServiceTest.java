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
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationToolkitSharedFolderServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");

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
  void givenConfiguredShareWhenCreateDiscardStagingDirectoryThenUsesConfiguredRoot() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Path staging = service.createDiscardStagingDirectory();
    Path unrelated = Files.writeString(sharedFolder.resolve("unrelated.csv"), "keep");
    Files.writeString(staging.resolve("temporary.csv"), "temporary");

    assertEquals(sharedFolder, staging.getParent());
    service.deleteDiscardStagingDirectory(staging);

    assertFalse(Files.exists(staging));
    assertEquals("keep", Files.readString(unrelated));
  }

  @Test
  void givenExtractedFilesWhenSaveDiscardFilesThenStoresNamedDiskResources() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Path staging = service.createDiscardStagingDirectory();
    try {
      Path content = Files.writeString(staging.resolve("errors.csv"), "content", StandardCharsets.UTF_8);

      Map<String, Resource> stored = service.saveDiscardFiles(file(), Map.of("nested/errors.csv", content));

      Resource resource = stored.get("nested/errors.csv");
      assertInstanceOf(FileSystemResource.class, resource);
      assertEquals("content", resource.getContentAsString(StandardCharsets.UTF_8));
      assertEquals(directory().resolve("nested").resolve("errors.csv"), resource.getFile().toPath());
    } finally {
      service.deleteDiscardStagingDirectory(staging);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "../outside.csv", "/absolute.csv", "nested/../../../outside.csv"})
  void givenInvalidFileNameWhenSaveDiscardFilesThenRejectsPath(String name) throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Path staging = service.createDiscardStagingDirectory();
    try {
      Path content = Files.writeString(staging.resolve("errors.csv"), "content");
      MigrationFileExecution execution = file();
      Map<String, Path> contents = Map.of(name, content);

      InvalidValueException failure = assertThrows(InvalidValueException.class,
        () -> service.saveDiscardFiles(execution, contents));

      assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
      assertFalse(Files.exists(sharedFolder.resolve("discards")));
    } finally {
      service.deleteDiscardStagingDirectory(staging);
    }
  }

  @Test
  void givenExistingFileWhenSaveDiscardFilesThenReplacesWholeContent() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Path staging = service.createDiscardStagingDirectory();
    try {
      Path content = Files.writeString(staging.resolve("errors.csv"), "new");
      Files.createDirectories(directory());
      Files.writeString(directory().resolve("errors.csv"), "long old content");

      service.saveDiscardFiles(file(), Map.of("errors.csv", content));

      assertEquals("new", Files.readString(directory().resolve("errors.csv")));
      try (Stream<Path> entries = Files.list(directory())) {
        assertEquals(List.of(directory().resolve("errors.csv")), entries.toList());
      }
    } finally {
      service.deleteDiscardStagingDirectory(staging);
    }
  }

  @Test
  void givenDirectoryAsFileTargetWhenSaveDiscardFilesThenRemovesTemporaryFileOnFailure() throws IOException {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    Path staging = service.createDiscardStagingDirectory();
    try {
      Path content = Files.writeString(staging.resolve("errors.csv"), "content");
      Files.createDirectories(directory().resolve("errors.csv"));
      MigrationFileExecution execution = file();
      Map<String, Path> contents = Map.of("errors.csv", content);

      assertThrows(InvalidFileException.class, () -> service.saveDiscardFiles(execution, contents));

      try (Stream<Path> entries = Files.list(directory())) {
        assertEquals(List.of(directory().resolve("errors.csv")), entries.toList());
      }
    } finally {
      service.deleteDiscardStagingDirectory(staging);
    }
  }

  @Test
  void givenMissingSourceWhenSaveDiscardFilesThenReportsIoFailure() {
    MigrationToolkitSharedFolderService service = new MigrationToolkitSharedFolderService(properties(sharedFolder));
    MigrationFileExecution execution = file();
    Map<String, Path> contents = Map.of("errors.csv", sharedFolder.resolve("missing.csv"));

    assertThrows(InvalidFileException.class,
      () -> service.saveDiscardFiles(execution, contents));

    assertTrue(Files.isDirectory(directory()));
    assertFalse(Files.exists(directory().resolve("errors.csv")));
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

  private MigrationFileExecution file() {
    return MigrationFileExecution.builder().migrationId(MIGRATION_ID).uploadId(42L).build();
  }

  private Path directory() {
    return sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42");
  }
}
