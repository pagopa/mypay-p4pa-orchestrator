package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferOutcomeValidator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardDetailServiceTest {
  private static final UUID PARENT_ID = UUID.fromString("6c0bba84-b67b-4ce7-b8cf-5e1fc3209ab7");
  private static final UUID FILE_ID = UUID.fromString("df349850-8eac-49e3-9e82-c4a87903bd4b");
  private static final MigrationFileType TYPE = MigrationFileType.DEBT_POSITIONS;

  @Mock private MigrationFileExecutionRepository fileRepositoryMock;
  @Mock private MigrationFileExecutionDetailRepository detailRepositoryMock;
  private MigrationDiscardDetailService service;

  @BeforeEach
  void setUp() {
    service = new MigrationDiscardDetailService(fileRepositoryMock, detailRepositoryMock,
      new MigrationFileExecutionTransferOutcomeValidator());
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(fileRepositoryMock, detailRepositoryMock);
  }

  @Test
  void givenSeparateSourceExecutionsWhenFindSourceExecutionsThenPreservesOrder() {
    UUID secondFileId = UUID.fromString("d97aa8b7-2544-4a95-9596-a6b80672f555");
    MigrationFileExecution first = file(FILE_ID, MigrationFileExecutionStatus.WARNING);
    MigrationFileExecution second = file(secondFileId, MigrationFileExecutionStatus.FAILED);
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE))
      .thenReturn(List.of(first, second));

    assertEquals(List.of(first, second), service.findSourceExecutions(PARENT_ID, TYPE));

    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE);
  }

  @Test
  void givenNoSourceFilesWhenFindSourceExecutionsThenReturnsEmpty() {
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE))
      .thenReturn(List.of());

    assertTrue(service.findSourceExecutions(PARENT_ID, TYPE).isEmpty());

    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, mode = EnumSource.Mode.EXCLUDE,
    names = {"COMPLETED", "WARNING", "FAILED"})
  void givenNonFinalSourceWhenFindDiscardDetailsThenFails(MigrationFileExecutionStatus status) {
    MigrationFileExecution source = file(FILE_ID, status);

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.findDiscardDetails(source));

    assertEquals("MIGRATION_DISCARD_SOURCE_NOT_FINAL", failure.getCode());
  }

  @Test
  void givenMissingDiscardReferenceWhenFindDiscardDetailsThenThrowsNotFound() {
    MigrationFileExecution source = file(FILE_ID, MigrationFileExecutionStatus.WARNING);
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(detail(FILE_ID, "IPA", " ")));

    NotFoundException failure = assertThrows(NotFoundException.class,
      () -> service.findDiscardDetails(source));

    assertEquals("MIGRATION_DISCARD_FILE_NOT_FOUND", failure.getCode());
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"COMPLETED", "WARNING", "FAILED"})
  void givenDetailsWithIpaInFileNameWhenFindDiscardDetailsThenRetainsDetails(MigrationFileExecutionStatus status) {
    MigrationFileExecutionDetail first = detail(FILE_ID, "IPA1", "discard_IPA1.zip");
    MigrationFileExecutionDetail second = detail(FILE_ID, "IPA2", "IPA2_discard.zip");
    MigrationFileExecution source = file(FILE_ID, status);
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(first, second));

    assertEquals(List.of(first, second), service.findDiscardDetails(source));

    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "OTHER", "ipa"})
  void givenMissingOrMismatchedIpaWhenFindDiscardDetailsThenFails(String ipa) {
    MigrationFileExecution source = file(FILE_ID, MigrationFileExecutionStatus.WARNING);
    MigrationFileExecutionDetail detail = detail(FILE_ID, ipa, "discard_IPA.zip");
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(detail));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.findDiscardDetails(source));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL);
  }

  private static MigrationFileExecution file(UUID id, MigrationFileExecutionStatus status) {
    return MigrationFileExecution.builder().id(id).status(status).build();
  }

  private static MigrationFileExecutionDetail detail(UUID fileId, String ipa, String discardName) {
    return MigrationFileExecutionDetail.builder().id(UUID.randomUUID()).migrationFileExecutionId(fileId)
      .ipaCode(ipa).discardFileName(discardName).build();
  }
}
