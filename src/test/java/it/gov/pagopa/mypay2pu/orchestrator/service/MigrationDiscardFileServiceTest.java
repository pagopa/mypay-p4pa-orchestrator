package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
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
  private static final UUID FILE_ID = UUID.fromString("df349850-8eac-49e3-9e82-c4a87903bd4b");
  private static final String EXTRACTION_ID = "extract-123";
  private static final String CONTENT = "logicalKey;error\nkey-1;Invalid row\n";

  @Mock private PuMigrationService puMigrationServiceMock;
  @Mock private MigrationFileExecutionRepository fileRepositoryMock;
  @TempDir private Path testDirectory;

  private Path tmpFolder;
  private Path extractorOutputPath;
  private MigrationDiscardFileService service;
  private MigrationFileExecution sourceExecution;

  @BeforeEach
  void setUp() throws IOException {
    tmpFolder = testDirectory.resolve("tmp");
    extractorOutputPath = Files.createDirectory(testDirectory.resolve("extractor-output"));
    service = new MigrationDiscardFileService(puMigrationServiceMock, new ZipFileService(10, 4096, 100),
      fileRepositoryMock,
      new FoldersProperties(tmpFolder.toString()),
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())));
    sourceExecution = file(42L);
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(puMigrationServiceMock, fileRepositoryMock);
  }

  @Test
  void givenArchiveWhenDownloadDiscardFilesThenUnzipsIntoExtractionDiscardsDirectory() throws IOException {
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("nested/errors.csv", CONTENT));
    stubSource();

    List<Path> result = service.downloadDiscardFiles(file(42L));

    Path discard = discardDirectory().resolve("nested").resolve("errors.csv");
    assertEquals(List.of(discard), result);
    assertEquals(CONTENT, Files.readString(discard, StandardCharsets.UTF_8));
    assertEquals(discard, service.retrieveFile(detail(Path.of("nested", "errors.csv").toString())));
    verify(fileRepositoryMock).findById(FILE_ID);
    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenNoArchiveWhenDownloadDiscardFilesThenReturnsEmptyResult() {
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(null);

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertFalse(Files.exists(discardDirectory()));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenEmptyZipWhenDownloadDiscardFilesThenCreatesEmptyDiscardsDirectory() throws IOException {
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive());

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenDirectoryOnlyZipWhenDownloadDiscardFilesThenReturnsEmptyResult() throws IOException {
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("empty/", ""));

    assertTrue(service.downloadDiscardFiles(file(42L)).isEmpty());

    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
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
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenThrow(cause);
    MigrationFileExecution execution = file(42L);

    assertSame(cause, assertThrows(InvalidValueException.class, () -> service.downloadDiscardFiles(execution)));
    assertTmpDirectoryIsEmpty();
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
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive);
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenArchiveExceedingUnzipLimitWhenDownloadDiscardFilesThenCleansTemporaryZip() throws IOException {
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", "x".repeat(4097)));
    MigrationFileExecution execution = file(42L);

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(execution));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenDistinctUploadsWhenDownloadDiscardFilesThenUsesEachExtractionDirectory() throws IOException {
    MigrationFileExecution secondFile = file(43L);
    secondFile.setExtractionId("extract-456");
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "first"));
    when(puMigrationServiceMock.getMigrationErrors(43L)).thenReturn(archive("errors.csv", "second"));

    service.downloadDiscardFiles(file(42L));
    List<Path> secondResult = service.downloadDiscardFiles(secondFile);

    assertEquals("first", Files.readString(discardDirectory().resolve("errors.csv")));
    assertEquals(extractorOutputPath.resolve("extract-456").resolve("discards").resolve("errors.csv"),
      secondResult.getFirst());
    assertEquals("second", Files.readString(secondResult.getFirst()));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenMissingReferenceWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail missingName = detail(" ");
    MigrationFileExecutionDetail missingFile = detail("discard.csv");
    missingFile.setMigrationFileExecutionId(null);

    assertThrows(NotFoundException.class, () -> service.retrieveFile(missingName));
    assertThrows(InvalidValueException.class, () -> service.retrieveFile(missingFile));
  }

  @Test
  void givenMissingSourceWhenRetrieveFileThenThrowsNotFound() {
    when(fileRepositoryMock.findById(FILE_ID)).thenReturn(Optional.empty());
    MigrationFileExecutionDetail discardDetail = detail("discard.csv");

    assertThrows(NotFoundException.class, () -> service.retrieveFile(discardDetail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " "})
  void givenMissingExtractionIdWhenRetrieveFileThenThrowsNotFound(String extractionId) {
    sourceExecution.setExtractionId(extractionId);
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail("discard.csv");

    assertThrows(NotFoundException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @ParameterizedTest
  @ValueSource(strings = {".", "..", "\u0000"})
  void givenInvalidExtractionIdWhenRetrieveFileThenFails(String extractionId) {
    sourceExecution.setExtractionId(extractionId);
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail("discard.csv");

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenNestedExtractionIdWhenRetrieveFileThenFails() {
    sourceExecution.setExtractionId(Path.of("nested", "extraction").toString());
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail("discard.csv");

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenDiscardOutsideDirectoryWhenRetrieveFileThenFails() {
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail(Path.of("..", "discard.csv").toString());

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenAbsoluteDiscardPathWhenRetrieveFileThenFails() {
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail(testDirectory.resolve("discard.csv").toString());

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenMissingDiscardFileWhenRetrieveFileThenThrowsNotFound() {
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail("missing.csv");

    assertThrows(NotFoundException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenDirectoryInsteadOfFileWhenRetrieveFileThenThrowsInvalidFile() throws IOException {
    Files.createDirectories(discardDirectory().resolve("directory"));
    stubSource();
    MigrationFileExecutionDetail discardDetail = detail("directory");

    assertThrows(InvalidFileException.class, () -> service.retrieveFile(discardDetail));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  private void stubSource() {
    when(fileRepositoryMock.findById(FILE_ID)).thenReturn(Optional.of(sourceExecution));
  }

  private static MigrationFileExecutionDetail detail(String fileName) {
    return MigrationFileExecutionDetail.builder().id(UUID.randomUUID()).migrationFileExecutionId(FILE_ID)
      .discardFileName(fileName).build();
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
      .id(FILE_ID)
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
