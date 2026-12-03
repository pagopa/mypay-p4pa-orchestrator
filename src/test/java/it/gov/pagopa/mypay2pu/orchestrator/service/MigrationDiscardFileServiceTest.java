package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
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
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardFileServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final String CONTENT = "logicalKey;error\nkey-1;Invalid row\n";

  @Mock private PuMigrationService puMigrationService;
  @TempDir private Path sharedFolder;

  private MigrationDiscardFileService service;

  @BeforeEach
  void setUp() {
    service = new MigrationDiscardFileService(puMigrationService, new ZipFileService(10, 4096, 100),
      new MigrationToolkitSharedFolderService(
        new MigrationTransferProperties(new MigrationTransferProperties.Storage(sharedFolder.toString()))));
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(puMigrationService);
  }

  @Test
  void givenArchiveWhenDownloadDiscardFilesThenStoresExtractedFilesUsingReferenceLayout() throws IOException {
    when(puMigrationService.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", CONTENT, "nested/second.csv", "second content"));

    Map<String, Resource> result = service.downloadDiscardFiles(file(42L));

    assertEquals(2, result.size());
    assertInstanceOf(FileSystemResource.class, result.get("errors.csv"));
    assertEquals(CONTENT, result.get("errors.csv").getContentAsString(StandardCharsets.UTF_8));
    assertEquals("second content", result.get("nested/second.csv").getContentAsString(StandardCharsets.UTF_8));
    assertEquals(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42").resolve("errors.csv"),
      result.get("errors.csv").getFile().toPath());
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenDistinctUploadsWhenDownloadDiscardFilesThenKeepsContentsSeparate() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "first"));
    when(puMigrationService.getMigrationErrors(43L)).thenReturn(archive("errors.csv", "second"));

    Map<String, Resource> first = service.downloadDiscardFiles(file(42L));
    Map<String, Resource> second = service.downloadDiscardFiles(file(43L));

    assertEquals("first", first.get("errors.csv").getContentAsString(StandardCharsets.UTF_8));
    assertEquals("second", second.get("errors.csv").getContentAsString(StandardCharsets.UTF_8));
    verify(puMigrationService).getMigrationErrors(42L);
    verify(puMigrationService).getMigrationErrors(43L);
  }

  @Test
  void givenNoContentWhenDownloadDiscardFilesThenReturnsNoFiles() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(null);

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertNoStagingDirectories();
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenNotFoundWhenDownloadDiscardFilesThenReturnsNoFiles() {
    when(puMigrationService.getMigrationErrors(42L)).thenThrow(HttpClientErrorException.create(
      HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], null));

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenEmptyResponseWhenDownloadDiscardFilesThenReturnsNoFilesAndCleansStaging() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(new ByteArrayResource(new byte[0]));

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertNoStagingDirectories();
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenDownloadFailureWhenDownloadDiscardFilesThenPropagatesFailure() {
    ResourceAccessException cause = new ResourceAccessException("PU unavailable");
    when(puMigrationService.getMigrationErrors(42L)).thenThrow(cause);
    MigrationFileExecution execution = file(42L);

    assertSame(cause, assertThrows(ResourceAccessException.class, () -> service.downloadDiscardFiles(execution)));

    verify(puMigrationService).getMigrationErrors(42L);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(longs = {0, -1})
  void givenInvalidUploadIdWhenDownloadDiscardFilesThenRejectsBeforeDownloading(Long uploadId) {
    MigrationFileExecution execution = file(uploadId);
    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.downloadDiscardFiles(execution));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
  }

  @Test
  void givenUnreadableArchiveWhenDownloadDiscardFilesThenPreservesFailureAndCleansStaging() throws IOException {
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
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive);
    MigrationFileExecution execution = file(42L);

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.downloadDiscardFiles(execution));

    assertSame(cause, failure.getCause());
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenLateUnsafeEntryWhenDownloadDiscardFilesThenRejectsWithoutPublishingPartialFiles() throws IOException {
    when(puMigrationService.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", CONTENT, "../outside.csv", "unsafe"));
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenDuplicateEntriesWhenDownloadDiscardFilesThenRejectsArchive() throws IOException {
    Resource archive = archive("a.csv", CONTENT, "b.csv", CONTENT);
    byte[] duplicateNames = new String(archive.getContentAsByteArray(), StandardCharsets.ISO_8859_1)
      .replace("b.csv", "a.csv").getBytes(StandardCharsets.ISO_8859_1);
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(new ByteArrayResource(duplicateNames));
    MigrationFileExecution execution = file(42L);

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.downloadDiscardFiles(execution));

    assertEquals("Duplicate ZIP entry: a.csv", failure.getMessage());
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "empty/"})
  void givenArchiveWithoutFilesWhenDownloadDiscardFilesThenReturnsEmptyResult(String directory) throws IOException {
    Resource archive = directory.isEmpty() ? archive() : archive(directory, "");
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive);

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenInvalidArchiveWhenDownloadDiscardFilesThenRejectsArchive() throws IOException {
    when(puMigrationService.getMigrationErrors(42L))
      .thenReturn(new ByteArrayResource("not a ZIP".getBytes(StandardCharsets.UTF_8)));
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenArchiveExceedingLimitsWhenDownloadDiscardFilesThenRejectsAndCleansStaging() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "x".repeat(4097)));
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenRepeatedDownloadWhenDownloadDiscardFilesThenReplacesWholeContent() throws IOException {
    when(puMigrationService.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", "long old content"), archive("errors.csv", "new"));

    service.downloadDiscardFiles(file(42L));
    Map<String, Resource> result = service.downloadDiscardFiles(file(42L));

    assertEquals("new", result.get("errors.csv").getContentAsString(StandardCharsets.UTF_8));
    assertNoStagingDirectories();
    verify(puMigrationService, times(2)).getMigrationErrors(42L);
  }

  @Test
  void givenStorageFailureWhenDownloadDiscardFilesThenPropagatesFailureAndCleansStaging() throws IOException {
    Files.createFile(sharedFolder.resolve("discards"));
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive("errors.csv", CONTENT));
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));

    assertNoStagingDirectories();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  private void assertNoStagingDirectories() throws IOException {
    try (Stream<Path> entries = Files.list(sharedFolder)) {
      assertTrue(entries.noneMatch(path -> path.getFileName().toString().startsWith("discard-")));
    }
  }

  private MigrationFileExecution file(Long uploadId) {
    return MigrationFileExecution.builder().migrationId(MIGRATION_ID).uploadId(uploadId).build();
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
