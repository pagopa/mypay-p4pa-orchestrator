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
  void givenSeparatePartialDetailsWhenFindDiscardDetailsThenPreservesSourceAndOrder() {
    UUID secondFileId = UUID.fromString("d97aa8b7-2544-4a95-9596-a6b80672f555");
    MigrationFileExecution first = file(FILE_ID, MigrationFileExecutionStatus.WARNING);
    MigrationFileExecution second = file(secondFileId, MigrationFileExecutionStatus.FAILED);
    MigrationFileExecutionDetail firstDetail = detail(FILE_ID, "IPA", "first.csv");
    MigrationFileExecutionDetail secondDetail = detail(secondFileId, "IPA", "second.csv");
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE))
      .thenReturn(List.of(first, second));
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(firstDetail));
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      secondFileId, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(secondDetail));

    assertEquals(List.of(firstDetail, secondDetail),
      service.findDiscardDetails(PARENT_ID, TYPE));

    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      secondFileId, MigrationFileExecutionDetailStatus.PARTIAL);
  }

  @Test
  void givenNoSourceFilesWhenFindDiscardDetailsThenReturnsEmpty() {
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE))
      .thenReturn(List.of());

    assertTrue(service.findDiscardDetails(PARENT_ID, TYPE).isEmpty());

    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, mode = EnumSource.Mode.EXCLUDE,
    names = {"COMPLETED", "WARNING", "FAILED"})
  void givenNonFinalSourceWhenFindDiscardDetailsThenFails(MigrationFileExecutionStatus status) {
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE))
      .thenReturn(List.of(file(FILE_ID, status)));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.findDiscardDetails(PARENT_ID, TYPE));

    assertEquals("MIGRATION_DISCARD_SOURCE_NOT_FINAL", failure.getCode());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, TYPE);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileType.class, names = {"ORGANIZATIONS", "DEBT_POSITIONS"})
  void givenMissingDiscardReferenceWhenFindDiscardDetailsThenThrowsNotFound(MigrationFileType type) {
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, type))
      .thenReturn(List.of(file(FILE_ID, MigrationFileExecutionStatus.WARNING)));
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(detail(FILE_ID, "IPA", " ")));

    NotFoundException failure = assertThrows(NotFoundException.class,
      () -> service.findDiscardDetails(PARENT_ID, type));

    assertEquals("MIGRATION_DISCARD_FILE_NOT_FOUND", failure.getCode());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, type);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileType.class, names = {"ORGANIZATIONS", "DEBT_POSITIONS"})
  void givenDetailWithoutIpaWhenFindDiscardDetailsThenRetainsDetail(MigrationFileType type) {
    MigrationFileExecutionDetail detail = detail(FILE_ID, null, "discard.csv");
    MigrationFileExecution source = file(FILE_ID, MigrationFileExecutionStatus.WARNING);
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, type))
      .thenReturn(List.of(source));
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
      FILE_ID, MigrationFileExecutionDetailStatus.PARTIAL)).thenReturn(List.of(detail));

    assertEquals(List.of(detail), service.findDiscardDetails(PARENT_ID, type));

    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(PARENT_ID, type);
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
