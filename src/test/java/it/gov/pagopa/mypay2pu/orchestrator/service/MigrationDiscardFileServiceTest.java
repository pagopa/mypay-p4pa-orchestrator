package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardFileServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final String EXTRACTION_ID = "extract-123";
  private static final String CONTENT = "logicalKey;error\nkey-1;Invalid row\n";

  @Mock private PuMigrationService puMigrationService;
  @TempDir private Path testDirectory;

  private Path tmpFolder;
  private Path extractorOutputPath;
  private MigrationDiscardFileService service;

  @BeforeEach
  void setUp() throws IOException {
    tmpFolder = Files.createDirectory(testDirectory.resolve("tmp"));
    extractorOutputPath = Files.createDirectory(testDirectory.resolve("extractor-output"));
    service = new MigrationDiscardFileService(puMigrationService, new ZipFileService(10, 4096, 100),
      new FoldersProperties(tmpFolder.toString()),
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())));
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(puMigrationService);
  }

  @Test
  void givenArchiveWhenDownloadDiscardFilesThenUnzipsIntoExtractionDiscardsDirectory() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive("errors.csv", CONTENT));

    List<Path> result = service.downloadDiscardFiles(file(42L));

    Path discard = discardDirectory().resolve("errors.csv");
    assertEquals(List.of(discard), result);
    assertEquals(CONTENT, Files.readString(discard, StandardCharsets.UTF_8));
    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenNoArchiveWhenDownloadDiscardFilesThenReturnsEmptyResult() {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(null);

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertFalse(Files.exists(discardDirectory()));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenEmptyZipWhenDownloadDiscardFilesThenCreatesEmptyDiscardsDirectory() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive());

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenDirectoryOnlyZipWhenDownloadDiscardFilesThenReturnsEmptyResult() throws IOException {
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive("empty/", ""));

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenInvalidExtractionIdWhenDownloadDiscardFilesThenRejectsPathBeforeDownloading() {
    MigrationFileExecution execution = file(42L);
    execution.setExtractionId("../outside");

    assertThrows(InvalidValueException.class, () -> service.downloadDiscardFiles(execution));

    assertTrue(Files.isDirectory(tmpFolder));
  }

  @Test
  void givenDownloadFailureWhenDownloadDiscardFilesThenPropagatesFailure() {
    InvalidValueException cause = new InvalidValueException("PU_MIGRATION_ERROR", "PU returned an error");
    when(puMigrationService.getMigrationErrors(42L)).thenThrow(cause);
    MigrationFileExecution execution = file(42L);

    assertSame(cause, assertThrows(InvalidValueException.class, () -> service.downloadDiscardFiles(execution)));

    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenUnreadableArchiveWhenDownloadDiscardFilesThenCleansTemporaryZip() {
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

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));

    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenArchiveExceedingUnzipLimitWhenDownloadDiscardFilesThenCleansTemporaryZip() throws IOException {
    when(puMigrationService.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", "x".repeat(4097)));
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));

    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
  }

  @Test
  void givenDistinctUploadsWhenDownloadDiscardFilesThenUsesEachExtractionDirectory() throws IOException {
    MigrationFileExecution secondFile = file(43L);
    secondFile.setExtractionId("extract-456");
    when(puMigrationService.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "first"));
    when(puMigrationService.getMigrationErrors(43L)).thenReturn(archive("errors.csv", "second"));

    service.downloadDiscardFiles(file(42L));
    List<Path> secondResult = service.downloadDiscardFiles(secondFile);

    assertEquals("first", Files.readString(discardDirectory().resolve("errors.csv")));
    assertEquals(extractorOutputPath.resolve("extract-456").resolve("discards").resolve("errors.csv"),
      secondResult.getFirst());
    assertEquals("second", Files.readString(secondResult.getFirst()));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationService).getMigrationErrors(42L);
    verify(puMigrationService).getMigrationErrors(43L);
  }

  private void assertTmpDirectoryIsEmpty() {
    try (Stream<Path> entries = Files.list(tmpFolder)) {
      assertTrue(entries.findAny().isEmpty());
    } catch (IOException failure) {
      throw new AssertionError("Cannot inspect temporary folder", failure);
    }
  }

  private MigrationFileExecution file(Long uploadId) {
    return MigrationFileExecution.builder()
      .migrationId(MIGRATION_ID)
      .uploadId(uploadId)
      .extractionId(EXTRACTION_ID)
      .build();
  }

  private Path discardDirectory() {
    return extractorOutputPath.resolve(EXTRACTION_ID).resolve("discards");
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
