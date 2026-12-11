package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RejectFileRetrieverServiceTest {
  private static final UUID FILE_ID = UUID.fromString("df349850-8eac-49e3-9e82-c4a87903bd4b");
  @TempDir private Path tempDir;
  @Mock private MigrationFileExecutionRepository fileRepositoryMock;
  private RejectFileRetrieverService service;

  @BeforeEach
  void setUp() {
    service = new RejectFileRetrieverService(fileRepositoryMock,
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(tempDir.toString())));
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(fileRepositoryMock);
  }

  @Test
  void givenDownloadedDiscardWhenRetrieveFileThenReturnsUnchangedFile() throws IOException {
    Path directory = Files.createDirectories(tempDir.resolve("extraction").resolve("discards").resolve("nested"));
    Path source = Files.writeString(directory.resolve("reject.csv"), "IPA;key\nIPA;value\n");
    MigrationFileExecutionDetail detail = detail(Path.of("nested", "reject.csv").toString());
    stubExtraction("extraction");

    Path result = service.retrieveFile(detail);

    assertEquals(source.toAbsolutePath().normalize(), result);
    assertEquals("IPA;key\nIPA;value\n", Files.readString(source));
    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenMissingReferenceWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail missingName = detail(" ");
    MigrationFileExecutionDetail missingFile = detail("reject.csv");
    missingFile.setMigrationFileExecutionId(null);

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(missingName));
    assertThrows(InvalidValueException.class, () -> service.retrieveFile(missingFile));
  }

  @Test
  void givenUnknownSourceWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail detail = detail("reject.csv");
    when(fileRepositoryMock.findById(FILE_ID)).thenReturn(Optional.empty());

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(detail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", ".", ".."})
  void givenInvalidExtractionIdWhenRetrieveFileThenFails(String extractionId) {
    MigrationFileExecutionDetail detail = detail("reject.csv");
    stubExtraction(extractionId);

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(detail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenNestedExtractionIdWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail detail = detail("reject.csv");
    stubExtraction(Path.of("nested", "extraction").toString());

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(detail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenDiscardOutsideDirectoryWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail detail = detail(Path.of("..", "reject.csv").toString());
    stubExtraction("extraction");

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(detail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenAbsoluteDiscardPathWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail detail = detail(tempDir.resolve("reject.csv").toString());
    stubExtraction("extraction");

    assertThrows(InvalidValueException.class, () -> service.retrieveFile(detail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  @Test
  void givenMissingDiscardFileWhenRetrieveFileThenFails() {
    MigrationFileExecutionDetail detail = detail("missing.csv");
    stubExtraction("extraction");

    assertThrows(InvalidFileException.class, () -> service.retrieveFile(detail));

    verify(fileRepositoryMock).findById(FILE_ID);
  }

  private void stubExtraction(String extractionId) {
    when(fileRepositoryMock.findById(FILE_ID))
      .thenReturn(Optional.of(MigrationFileExecution.builder().id(FILE_ID).extractionId(extractionId).build()));
  }

  private static MigrationFileExecutionDetail detail(String fileName) {
    return MigrationFileExecutionDetail.builder().id(UUID.randomUUID()).migrationFileExecutionId(FILE_ID)
      .discardFileName(fileName).build();
  }
}
