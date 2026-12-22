package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileEncryptionService;
import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;
import it.gov.pagopa.mypay2pu.orchestrator.utils.FileUtils;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardFileServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final UUID FILE_ID = UUID.fromString("df349850-8eac-49e3-9e82-c4a87903bd4b");
  private static final String EXTRACTION_ID = "extract-123";
  private static final String CONTENT = "logicalKey;error\nkey-1;Invalid row\n";

  @Mock private PuMigrationService puMigrationServiceMock;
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
      new FoldersProperties(tmpFolder.toString()),
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())),
      new FileEncryptionService("password", false));
    sourceExecution = file(42L);
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(puMigrationServiceMock);
  }

  @Test
  void givenArchiveWhenDownloadDiscardFilesThenStoresFilesInExtractionDiscardsDirectory() throws IOException {
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("nested/errors.csv", CONTENT));

    List<Path> result = service.downloadDiscardFiles(file(42L));

    Path discard = discardDirectory().resolve("nested").resolve("errors.csv");
    assertEquals(List.of(discard), result);
    assertEquals(CONTENT, Files.readString(discard, StandardCharsets.UTF_8));
    assertTrue(Files.isDirectory(discardDirectory()));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenExistingDiscardWhenDownloadDiscardFilesThenReplacesItAndCleansTemporaryFiles() throws IOException {
    Files.createDirectories(discardDirectory());
    Path existing = Files.writeString(discardDirectory().resolve("errors.csv"), "previous longer content");
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "new"));

    List<Path> result = service.downloadDiscardFiles(sourceExecution);

    assertEquals(List.of(existing), result);
    assertEquals("new", Files.readString(existing));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenEncryptedDownloadWhenExtractingThenUsesAndCleansIsolatedTemporaryDirectory() throws IOException {
    ZipFileService zipFileService = spy(new ZipFileService(10, 4096, 100));
    service = new MigrationDiscardFileService(puMigrationServiceMock, zipFileService,
      new FoldersProperties(tmpFolder.toString()),
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())),
      new FileEncryptionService("password", true));
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("errors.csv", CONTENT));

    service.downloadDiscardFiles(sourceExecution);

    ArgumentCaptor<Path> archivePath = ArgumentCaptor.forClass(Path.class);
    ArgumentCaptor<Path> extractionPath = ArgumentCaptor.forClass(Path.class);
    verify(zipFileService).unzip(archivePath.capture(), extractionPath.capture());
    Path workingDirectory = extractionPath.getValue().getParent();
    assertTrue(workingDirectory.startsWith(tmpFolder));
    assertNotEquals(tmpFolder, workingDirectory);
    assertEquals(workingDirectory, archivePath.getValue().getParent());
    assertFalse(Files.exists(workingDirectory));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenEncryptedModeWhenDownloadDiscardFilesThenEncryptsAfterUnzipAndCanRetrieve() throws IOException {
    service = encryptedService();
    byte[] innerZip = archive("errors.csv", CONTENT).getInputStream().readAllBytes();
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(output)) {
      zip.putNextEntry(new ZipEntry("ERROR-example.zip"));
      zip.write(innerZip);
      zip.closeEntry();
    }
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(new ByteArrayResource(output.toByteArray()));

    List<Path> paths = service.downloadDiscardFiles(sourceExecution);
    assertEquals(List.of(discardDirectory().resolve("ERROR-example.zip.cipher")), paths);
    assertTrue(Files.exists(paths.getFirst()));
    assertFalse(Files.exists(discardDirectory().resolve("ERROR-example.zip")));
    List<Path> files = retrieveFile(sourceExecution, detail("ERROR-example.zip"));
    assertEquals(CONTENT, Files.readString(files.getFirst()));
    FileUtils.deletePath(files.getFirst().getParent());
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenEncryptedZipWithNestedCsvWhenRetrieveFileThenRemovesDecryptedZip() throws IOException {
    service = encryptedService();
    Files.createDirectories(discardDirectory());
    Path archive = Files.write(discardDirectory().resolve("discard.zip"),
      archive("nested/errors.csv", CONTENT).getInputStream().readAllBytes());
    Path cipher = AESUtils.encrypt("password", archive.toFile()).toPath();
    Files.delete(archive);

    List<Path> files = retrieveFile(sourceExecution, detail("discard.zip"));

    Path csv = files.getFirst();
    Path workingDirectory = tmpFolder.resolve(tmpFolder.relativize(csv).getName(0));
    assertEquals(CONTENT, Files.readString(csv));
    assertFalse(Files.exists(workingDirectory.resolve("discard.zip")));
    assertTrue(Files.exists(cipher));
    FileUtils.deletePath(workingDirectory);
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenEncryptedModeWhenDownloadDiscardFilesTwiceThenReplacesCipherFile() throws IOException {
    service = encryptedService();
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", "first"), archive("errors.csv", "second"));

    service.downloadDiscardFiles(sourceExecution);
    service.downloadDiscardFiles(sourceExecution);

    try (InputStream input = AESUtils.decrypt("password", discardDirectory().resolve("errors.csv.cipher").toFile())) {
      assertEquals("second", new String(input.readAllBytes(), StandardCharsets.UTF_8));
    }
    assertFalse(Files.exists(discardDirectory().resolve("errors.csv")));
    verify(puMigrationServiceMock, times(2)).getMigrationErrors(42L);
  }

  @Test
  void givenSharedPlainFileWhenDownloadingEncryptedDiscardThenLeavesSharedFileUntouched() throws IOException {
    service = encryptedService();
    Files.createDirectories(discardDirectory());
    Path sharedFile = Files.writeString(discardDirectory().resolve("errors.csv"), "existing");
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "new"));

    List<Path> result = service.downloadDiscardFiles(sourceExecution);

    assertEquals("existing", Files.readString(sharedFile));
    try (InputStream input = AESUtils.decrypt("password", result.getFirst().toFile())) {
      assertEquals("new", new String(input.readAllBytes(), StandardCharsets.UTF_8));
    }
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenInvalidArchiveAfterValidEntryWhenDownloadingThenSharedFilesRemainUntouched() throws IOException {
    Files.createDirectories(discardDirectory());
    Path existing = Files.writeString(discardDirectory().resolve("errors.csv"), "existing");
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(archive("errors.csv", "new", "../invalid.csv", "invalid"));

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(sourceExecution));

    assertEquals("existing", Files.readString(existing));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenEncryptionFailureWhenDownloadingThenCleansIsolatedDirectory() throws IOException {
    FileEncryptionService encryptionService = mock(FileEncryptionService.class);
    service = new MigrationDiscardFileService(puMigrationServiceMock, new ZipFileService(10, 4096, 100),
      new FoldersProperties(tmpFolder.toString()),
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())),
      encryptionService);
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "content"));
    when(encryptionService.encryptFiles(anyList())).thenThrow(new IllegalStateException("encryption failed"));

    assertThrows(IllegalStateException.class, () -> service.downloadDiscardFiles(sourceExecution));

    assertFalse(Files.exists(discardDirectory().resolve("errors.csv")));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenCipherDestinationCannotBeReplacedWhenDownloadDiscardFilesThenRemovesPlainFiles() throws IOException {
    service = encryptedService();
    Path blocked = Files.createDirectories(discardDirectory().resolve("errors.csv.cipher"));
    Files.writeString(blocked.resolve("keep"), "existing");
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("errors.csv", "content"));

    assertThrows(InvalidFileException.class, () -> service.downloadDiscardFiles(sourceExecution));

    assertFalse(Files.exists(discardDirectory().resolve("errors.csv")));
    assertTrue(Files.exists(blocked.resolve("keep")));
    assertTmpDirectoryIsEmpty();
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenPlainDiscardWhenRetrieveFileWithEncryptionThenRejectsIt() throws IOException {
    service = encryptedService();
    Files.createDirectories(discardDirectory());
    Files.write(discardDirectory().resolve("discard.zip"), archive("errors.csv", CONTENT).getInputStream().readAllBytes());
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    assertThrows(NotFoundException.class, () -> retrieveFile(sourceExecution, discardDetail));
  }

  @Test
  void givenWrongPasswordWhenRetrieveFileThenCleansWorkingDirectory() throws IOException {
    service = encryptedService();
    Files.createDirectories(discardDirectory());
    Path archive = Files.write(discardDirectory().resolve("discard.zip"),
      archive("errors.csv", CONTENT).getInputStream().readAllBytes());
    AESUtils.encrypt("wrong-password", archive.toFile());
    Files.delete(archive);
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    assertThrows(IllegalStateException.class, () -> retrieveFile(sourceExecution, discardDetail));
    assertTmpDirectoryIsEmpty();
  }

  @Test
  void givenEncryptedUnsafeZipWhenRetrieveFileThenCleansDecryptedFile() throws IOException {
    service = encryptedService();
    Files.createDirectories(discardDirectory());
    Path archive = Files.write(discardDirectory().resolve("discard.zip"),
      archive("../outside.csv", "unsafe").getInputStream().readAllBytes());
    Path cipher = AESUtils.encrypt("password", archive.toFile()).toPath();
    Files.delete(archive);
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    assertThrows(InvalidFileException.class, () -> retrieveFile(sourceExecution, discardDetail));

    assertTrue(Files.exists(cipher));
    assertTmpDirectoryIsEmpty();
  }

  private MigrationDiscardFileService encryptedService() {
    return new MigrationDiscardFileService(puMigrationServiceMock, new ZipFileService(10, 4096, 100),
      new FoldersProperties(tmpFolder.toString()),
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())),
      new FileEncryptionService("password", true));
  }

  @Test
  void givenPuArchiveContainingDiscardZipWhenDownloadedAndRetrievedThenOnlyDiscardZipPersists() throws IOException {
    byte[] innerZip = archive("errors.csv", CONTENT).getInputStream().readAllBytes();
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(output)) {
      zip.putNextEntry(new ZipEntry("discard.zip"));
      zip.write(innerZip);
      zip.closeEntry();
    }
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(new ByteArrayResource(output.toByteArray()));

    Path discard = service.downloadDiscardFiles(sourceExecution).getFirst();
    List<Path> files = retrieveFile(sourceExecution, detail("discard.zip"));
    Path csv = files.getFirst();

    assertEquals(CONTENT, Files.readString(csv));
    FileUtils.deletePath(csv.getParent());
    assertTrue(Files.exists(discard));
    assertFalse(Files.exists(csv));
    assertTemporaryDirectoryIsEmpty();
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

  @ParameterizedTest
  @ValueSource(strings = {"", " "})
  void givenMissingExtractionIdWhenRetrieveFileThenThrowsInvalidValue(String extractionId) {
    sourceExecution.setExtractionId(extractionId);
    MigrationFileExecutionDetail discardDetail = detail("discard.csv");

    assertThrows(InvalidValueException.class, () -> retrieveFile(sourceExecution, discardDetail));
  }

  @Test
  void givenNestedExtractionIdWhenRetrieveFileThenExtractsCsvAndCleansTemporaryFiles() throws IOException {
    sourceExecution.setExtractionId(Path.of("nested", "extraction").toString());
    Path discard = Files.createDirectories(extractorOutputPath.resolve("nested").resolve("extraction").resolve("discards"))
      .resolve("discard.zip");
    Files.write(discard, archive("discard.csv", CONTENT).getInputStream().readAllBytes());
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    List<Path> files = retrieveFile(sourceExecution, discardDetail);
    Path csv = files.getFirst();

    assertTrue(tmpFolder.relativize(csv).getName(0).toString().startsWith("IPA1-extracted-"));
    assertFalse(Files.exists(discard.getParent().resolve(tmpFolder.getFileName())));
    assertEquals(CONTENT, Files.readString(csv));
    FileUtils.deletePath(csv.getParent());
    assertTrue(Files.exists(discard));
    assertFalse(Files.exists(csv));
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenDistinctDiscardsWithSameCsvNameWhenRetrievedThenExtractionsAreIsolated() throws IOException {
    Files.createDirectories(discardDirectory());
    Files.write(discardDirectory().resolve("first.zip"), archive("errors.csv", "first").getInputStream().readAllBytes());
    Files.write(discardDirectory().resolve("second.zip"), archive("errors.csv", "second").getInputStream().readAllBytes());

    List<Path> firstFiles = retrieveFile(sourceExecution, detail("first.zip"));
    List<Path> secondFiles = retrieveFile(sourceExecution, detail("second.zip"));
    Path first = firstFiles.getFirst();
    Path second = secondFiles.getFirst();

    assertNotEquals(first, second);
    assertTrue(tmpFolder.relativize(first).getName(0).toString().startsWith("IPA1-extracted-"));
    assertTrue(tmpFolder.relativize(second).getName(0).toString().startsWith("IPA1-extracted-"));
    assertEquals("first", Files.readString(first));
    assertEquals("second", Files.readString(second));
    FileUtils.deletePath(first.getParent());
    assertEquals("second", Files.readString(second));
    FileUtils.deletePath(second.getParent());
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenDifferentIpaCodesWhenRetrieveFileThenUsesIpaPrefixedDirectories() throws IOException {
    Files.createDirectories(discardDirectory());
    Files.write(discardDirectory().resolve("discard.zip"), archive("errors.csv", CONTENT).getInputStream().readAllBytes());
    MigrationFileExecutionDetail first = detail("discard.zip");
    MigrationFileExecutionDetail second = detail("discard.zip");
    second.setIpaCode("IPA2");

    List<Path> firstFiles = retrieveFile(sourceExecution, first);
    List<Path> secondFiles = retrieveFile(sourceExecution, second);

    assertTrue(tmpFolder.relativize(firstFiles.getFirst()).getName(0).toString().startsWith("IPA1-extracted-"));
    assertTrue(tmpFolder.relativize(secondFiles.getFirst()).getName(0).toString().startsWith("IPA2-extracted-"));
    FileUtils.deletePath(firstFiles.getFirst().getParent());
    FileUtils.deletePath(secondFiles.getFirst().getParent());
  }

  @Test
  void givenSameDiscardWhenRetrieveFileTwiceThenExtractionsAreIsolated() throws IOException {
    Files.createDirectories(discardDirectory());
    Files.write(discardDirectory().resolve("discard.zip"), archive("errors.csv", CONTENT).getInputStream().readAllBytes());
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    List<Path> firstFiles = retrieveFile(sourceExecution, discardDetail);
    List<Path> secondFiles = retrieveFile(sourceExecution, discardDetail);

    assertNotEquals(firstFiles.getFirst(), secondFiles.getFirst());
    FileUtils.deletePath(firstFiles.getFirst().getParent());
    assertEquals(CONTENT, Files.readString(secondFiles.getFirst()));
    FileUtils.deletePath(secondFiles.getFirst().getParent());
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenZipWithMultipleFilesWhenRetrieveFileThenReturnsExtractedFiles() throws IOException {
    Files.createDirectories(discardDirectory());
    Path discard = discardDirectory().resolve("discard.zip");
    Files.write(discard, archive("first.csv", "first", "second.csv", "second").getInputStream().readAllBytes());

    List<Path> files = retrieveFile(sourceExecution, detail("discard.zip"));

    assertEquals(2, files.size());
    assertEquals("first", Files.readString(files.getFirst()));
    assertEquals("second", Files.readString(files.getLast()));
    FileUtils.deletePath(files.getFirst().getParent());
    assertTrue(Files.exists(discard));
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenEmptyZipWhenRetrieveFileThenReturnsNoFilesAndCleansTemporaryArchive() throws IOException {
    Files.createDirectories(discardDirectory());
    Path discard = discardDirectory().resolve("discard.zip");
    Files.write(discard, archive().getInputStream().readAllBytes());

    assertEquals(List.of(), retrieveFile(sourceExecution, detail("discard.zip")));
    assertTrue(Files.exists(discard));
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenZipSlipWhenRetrieveFileThenRejectsUnsafePath() throws IOException {
    Files.createDirectories(discardDirectory());
    Path discard = discardDirectory().resolve("discard.zip");
    Files.write(discard, archive("errors.csv", CONTENT, "../outside.csv", "unsafe").getInputStream().readAllBytes());
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    assertThrows(InvalidFileException.class, () -> retrieveFile(sourceExecution, discardDetail));
    assertTrue(Files.exists(discard));
    assertFalse(Files.exists(tmpFolder.resolve("outside.csv")));
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenInvalidZipWhenRetrieveFileThenReturnsNoFilesAndCleansTemporaryArchive() throws IOException {
    Files.createDirectories(discardDirectory());
    Path discard = Files.writeString(discardDirectory().resolve("discard.zip"), "not a zip");

    assertEquals(List.of(), retrieveFile(sourceExecution, detail("discard.zip")));
    assertTrue(Files.exists(discard));
    assertTemporaryDirectoryIsEmpty();
  }

  @Test
  void givenZipExceedingLimitWhenRetrieveFileThenFails() throws IOException {
    Files.createDirectories(discardDirectory());
    Path discard = discardDirectory().resolve("discard.zip");
    Files.write(discard, archive("nested/errors.csv", "x".repeat(4097)).getInputStream().readAllBytes());
    MigrationFileExecutionDetail discardDetail = detail("discard.zip");

    assertThrows(InvalidFileException.class, () -> retrieveFile(sourceExecution, discardDetail));
    assertTrue(Files.exists(discard));
  }

  @Test
  void givenMissingFileWhenDeletionThenContinuesDeletingRemainingFiles() throws IOException {
    Path missing = testDirectory.resolve("missing.csv");
    Path file = Files.writeString(testDirectory.resolve("temporary.csv"), CONTENT);

    FileUtils.deletePath(missing);
    FileUtils.deletePath(file);

    assertFalse(Files.exists(file));
  }

  @Test
  void givenDiscardOutsideDirectoryWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail discardDetail = detail(Path.of("..", "discard.csv").toString());

    assertThrows(InvalidValueException.class, () -> retrieveFile(sourceExecution, discardDetail));
  }

  @Test
  void givenAbsoluteDiscardPathWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail discardDetail = detail(testDirectory.resolve("discard.csv").toString());

    assertThrows(InvalidValueException.class, () -> retrieveFile(sourceExecution, discardDetail));
  }

  @Test
  void givenMissingDiscardFileWhenRetrieveFileThenThrowsNotFound() {
    MigrationFileExecutionDetail discardDetail = detail("missing.csv");

    assertThrows(NotFoundException.class, () -> retrieveFile(sourceExecution, discardDetail));
  }

  @Test
  void givenDirectoryInsteadOfFileWhenRetrieveFileThenThrowsInvalidFile() throws IOException {
    Files.createDirectories(discardDirectory().resolve("directory"));
    MigrationFileExecutionDetail discardDetail = detail("directory");

    assertThrows(InvalidFileException.class, () -> retrieveFile(sourceExecution, discardDetail));
  }

  private List<Path> retrieveFile(MigrationFileExecution execution, MigrationFileExecutionDetail detail) {
    return service.retrieveFile(execution, detail);
  }

  private static MigrationFileExecutionDetail detail(String fileName) {
    return MigrationFileExecutionDetail.builder().id(UUID.randomUUID()).migrationFileExecutionId(FILE_ID)
      .ipaCode("IPA1").discardFileName(fileName).build();
  }

  private void assertTmpDirectoryIsEmpty() {
    try (Stream<Path> entries = Files.list(tmpFolder)) {
      assertTrue(entries.findAny().isEmpty());
    } catch (IOException failure) {
      throw new AssertionError("Cannot inspect temporary folder", failure);
    }
  }

  private void assertTemporaryDirectoryIsEmpty() {
    assertTmpDirectoryIsEmpty();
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
