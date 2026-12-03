package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardFileStorageServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final UUID OTHER_MIGRATION_ID = UUID.fromString("f57ffb7a-90f7-4964-bb88-afd581284332");
  private static final String CONTENT = "logicalKey;error\nkey-1;Invalid row\n";

  @TempDir private Path sharedFolder;
  @Mock private ZipFileService zipFileService;

  private MigrationDiscardFileStorageService service;

  @BeforeEach
  void setUp() {
    service = new MigrationDiscardFileStorageService(
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(sharedFolder.toString())),
      new ZipFileService(10, 4096, 100));
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(zipFileService);
  }

  @Test
  void givenArchiveWhenStoreArchiveThenSavesZipAndExtractedFiles() throws IOException {
    Resource archive = archive("errors.csv", CONTENT, "nested/second.csv", "second content");

    List<Path> result = service.storeArchive(MIGRATION_ID, 42L, archive);

    Path directory = directory(MIGRATION_ID, 42L);
    assertEquals(List.of(directory.resolve("contents").resolve("errors.csv"),
      directory.resolve("contents").resolve("nested").resolve("second.csv")), result);
    assertArrayEquals(archive.getContentAsByteArray(), Files.readAllBytes(directory.resolve("discards.zip")));
    assertEquals(CONTENT, Files.readString(result.getFirst(), StandardCharsets.UTF_8));
    assertEquals("second content", Files.readString(result.getLast(), StandardCharsets.UTF_8));
  }

  @Test
  void givenSameNamesAcrossUploadsAndMigrationsWhenStoreArchiveThenKeepsFilesSeparate() throws IOException {
    List<Path> first = service.storeArchive(MIGRATION_ID, 42L, archive("errors.csv", "first"));
    List<Path> second = service.storeArchive(MIGRATION_ID, 43L, archive("errors.csv", "second"));
    List<Path> third = service.storeArchive(OTHER_MIGRATION_ID, 42L, archive("errors.csv", "third"));

    assertEquals("first", Files.readString(first.getFirst()));
    assertEquals("second", Files.readString(second.getFirst()));
    assertEquals("third", Files.readString(third.getFirst()));
  }

  @Test
  void givenExistingFileWhenStoreArchiveThenReplacesWholeContent() throws IOException {
    service.storeArchive(MIGRATION_ID, 42L, archive("errors.csv", "long previous content"));
    Resource archive = archive("errors.csv", "new");

    List<Path> result = service.storeArchive(MIGRATION_ID, 42L, archive);

    assertEquals("new", Files.readString(result.getFirst()));
    assertArrayEquals(archive.getContentAsByteArray(),
      Files.readAllBytes(directory(MIGRATION_ID, 42L).resolve("discards.zip")));
  }

  @Test
  void givenEmptyResponseWhenStoreArchiveThenPublishesNothing() {
    List<Path> result = service.storeArchive(MIGRATION_ID, 42L, new ByteArrayResource(new byte[0]));

    assertTrue(result.isEmpty());
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @Test
  void givenEmptyZipWhenStoreArchiveThenRejectsArchiveWithoutPublishing() throws IOException {
    Resource archive = archive();

    assertThrows(InvalidFileException.class, () -> service.storeArchive(MIGRATION_ID, 42L, archive));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"not a ZIP", "PK"})
  void givenInvalidArchiveWhenStoreArchiveThenRejectsArchiveWithoutPublishing(String content) {
    Resource archive = new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8));

    assertThrows(InvalidFileException.class, () -> service.storeArchive(MIGRATION_ID, 42L, archive));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @Test
  void givenLateUnsafeEntryWhenStoreArchiveThenPublishesNothing() throws IOException {
    Resource archive = archive("errors.csv", CONTENT, "../outside.csv", "unsafe");

    assertThrows(InvalidFileException.class, () -> service.storeArchive(MIGRATION_ID, 42L, archive));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @Test
  void givenArchiveExceedingLimitsWhenStoreArchiveThenPublishesNothing() throws IOException {
    Resource archive = archive("errors.csv", "x".repeat(4097));

    assertThrows(InvalidFileException.class, () -> service.storeArchive(MIGRATION_ID, 42L, archive));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @Test
  void givenUnreadableArchiveWhenStoreArchiveThenPreservesFailure() {
    IOException cause = new IOException("Cannot read archive");
    Resource archive = new AbstractResource() {
      @Override
      public String getDescription() {
        return "Unreadable discard archive";
      }

      @Override
      public InputStream getInputStream() throws IOException {
        throw cause;
      }
    };

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.storeArchive(MIGRATION_ID, 42L, archive));

    assertSame(cause, failure.getCause());
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @Test
  void givenBlockedSharedFolderWhenStoreArchiveThenReportsWriteFailure() throws IOException {
    Files.createFile(sharedFolder.resolve("discards"));
    Resource archive = archive("errors.csv", CONTENT);

    assertThrows(InvalidFileException.class, () -> service.storeArchive(MIGRATION_ID, 42L, archive));
  }

  @Test
  void givenBlockedArchiveTargetWhenStoreArchiveThenRemovesTemporaryFile() throws IOException {
    Path directory = Files.createDirectories(directory(MIGRATION_ID, 42L));
    Files.createDirectory(directory.resolve("discards.zip"));
    Resource archive = archive("errors.csv", CONTENT);

    assertThrows(InvalidFileException.class, () -> service.storeArchive(MIGRATION_ID, 42L, archive));

    try (Stream<Path> files = Files.list(directory)) {
      assertEquals(List.of(directory.resolve("discards.zip")), files.toList());
    }
  }

  @Test
  void givenUnzipFailureWhenStoreArchiveThenRemovesPlaintextStaging() throws IOException {
    MigrationDiscardFileStorageService storage = new MigrationDiscardFileStorageService(
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(sharedFolder.toString())),
      zipFileService);
    Resource archive = archive("errors.csv", CONTENT);
    InvalidFileException cause = new InvalidFileException("Invalid entry");
    when(zipFileService.unzip(
      argThat(path -> path.getFileName().toString().equals("discards.zip")),
      argThat(path -> path.getFileName().toString().equals("contents")))).thenThrow(cause);

    assertSame(cause, assertThrows(InvalidFileException.class,
      () -> storage.storeArchive(MIGRATION_ID, 42L, archive)));

    ArgumentCaptor<Path> source = ArgumentCaptor.forClass(Path.class);
    ArgumentCaptor<Path> target = ArgumentCaptor.forClass(Path.class);
    verify(zipFileService).unzip(source.capture(), target.capture());
    assertEquals(source.getValue().getParent().resolve("contents"), target.getValue());
    assertFalse(source.getValue().startsWith(sharedFolder));
    assertFalse(Files.exists(source.getValue().getParent()));
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
  }

  @Test
  void givenSuccessfulUnzipWhenStoreArchiveThenRemovesPlaintextStaging() throws IOException {
    MigrationDiscardFileStorageService storage = new MigrationDiscardFileStorageService(
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(sharedFolder.toString())),
      zipFileService);
    Resource archive = archive("errors.csv", CONTENT);
    when(zipFileService.unzip(
      argThat(path -> path.getFileName().toString().equals("discards.zip")),
      argThat(path -> path.getFileName().toString().equals("contents")))).thenAnswer(invocation -> {
        Path target = invocation.getArgument(1);
        Files.createDirectories(target);
        return List.of(Files.writeString(target.resolve("errors.csv"), CONTENT, StandardCharsets.UTF_8));
      });

    List<Path> result = storage.storeArchive(MIGRATION_ID, 42L, archive);

    assertEquals(CONTENT, Files.readString(result.getFirst(), StandardCharsets.UTF_8));
    ArgumentCaptor<Path> source = ArgumentCaptor.forClass(Path.class);
    ArgumentCaptor<Path> target = ArgumentCaptor.forClass(Path.class);
    verify(zipFileService).unzip(source.capture(), target.capture());
    assertEquals(source.getValue().getParent().resolve("contents"), target.getValue());
    assertFalse(source.getValue().startsWith(sharedFolder));
    assertFalse(Files.exists(source.getValue().getParent()));
  }

  private Path directory(UUID migrationId, Long uploadId) {
    return sharedFolder.resolve("discards").resolve(migrationId.toString()).resolve(uploadId.toString());
  }

  private Resource archive(String... entries) throws IOException {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(output)) {
      for (int index = 0; index < entries.length; index += 2) {
        zip.putNextEntry(new ZipEntry(entries[index]));
        zip.write(entries[index + 1].getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    }
    return new ByteArrayResource(output.toByteArray());
  }
}
