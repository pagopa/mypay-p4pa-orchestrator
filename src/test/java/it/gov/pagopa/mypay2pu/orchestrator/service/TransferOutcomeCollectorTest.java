package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.TransferOutcomePollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.utils.Constants;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferOutcomeValidator;
import it.gov.pagopa.pu.migration.dto.generated.IngestionFlowFileStatus;
import it.gov.pagopa.pu.migration.dto.generated.UploadDetails;
import it.gov.pagopa.pu.migration.dto.generated.Uploads;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.InOrder;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.client.ResourceAccessException;

import static it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransferOutcomeCollectorTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final UUID FILE_ID = UUID.fromString("2f980de8-3891-4f69-96b8-f95de4f1d679");
  private static final MigrationFileType FILE_TYPE = MigrationFileType.ORGANIZATIONS;
  private static final LocalDateTime ACCEPTED_AT = LocalDateTime.of(2026, Month.NOVEMBER, 18, 12, 0);
  private static final Instant NOW = ACCEPTED_AT.atZone(Constants.ZONEID).toInstant();
  @Mock private MigrationFileExecutionTransferOutcomeService transferOutcomeServiceMock;
  @Mock private PuMigrationService puMigrationServiceMock;
  @Mock private MigrationDiscardFileService discardFileServiceMock;
  private MockedStatic<Instant> currentTimeMock;
  private int expectedTimeReads;

  @AfterEach
  void verifyMocks() {
    try {
      verifyNoMoreInteractions(transferOutcomeServiceMock, puMigrationServiceMock, discardFileServiceMock);
      if (currentTimeMock != null) {
        currentTimeMock.verify(Instant::now, times(expectedTimeReads));
        int expectedDeadlineCalculations = expectedTimeReads == 0 ? 0 : 1;
        currentTimeMock.verify(() -> Instant.ofEpochSecond(anyLong(), anyLong()),
          atLeast(expectedDeadlineCalculations));
        currentTimeMock.verify(() -> Instant.ofEpochSecond(anyLong()), atLeast(0));
        currentTimeMock.verify(() -> Instant.ofEpochMilli(anyLong()), atLeast(0));
        currentTimeMock.verify(() -> Instant.from(any(TemporalAccessor.class)), atLeast(expectedTimeReads));
        currentTimeMock.verifyNoMoreInteractions();
      }
    } finally {
      if (currentTimeMock != null) {
        currentTimeMock.close();
      }
    }
  }

  @Test
  void givenCollectorBeanWhenCollectThenUsesSystemTime() {
    MigrationFileExecution pending = file(WAITING_PU);
    pending.setUploadCompletedAt(LocalDateTime.now(Constants.ZONEID));
    Uploads completed = upload(UploadsStatusEnum.COMPLETED);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(completed);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, completed, List.of())).thenReturn(file(COMPLETED));

    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(MigrationFileExecutionTransferOutcomeService.class, () -> transferOutcomeServiceMock);
      context.registerBean(PuMigrationService.class, () -> puMigrationServiceMock);
      context.registerBean(MigrationDiscardFileService.class, () -> discardFileServiceMock);
      context.registerBean(MigrationFileExecutionTransferOutcomeValidator.class);
      context.registerBean(TransferOutcomePollingProperties.class,
        () -> new TransferOutcomePollingProperties(Duration.ofSeconds(1), Duration.ofHours(12)));
      context.register(TransferOutcomeCollector.class);
      context.refresh();

      context.getBean(TransferOutcomeCollector.class).collect(pending);
    }

    verify(discardFileServiceMock).downloadDiscardFiles(file(COMPLETED));
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock, times(2)).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, completed, List.of());
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
  }

  @ParameterizedTest
  @EnumSource(value = Month.class, names = {"JANUARY", "JULY"})
  void givenApplicationTimeBeforeDeadlineWhenCollectThenAcceptsOutcome(Month month) {
    MigrationFileExecution pending = file(WAITING_PU);
    LocalDateTime acceptedAt = LocalDateTime.of(2026, month, 18, 12, 0);
    pending.setUploadCompletedAt(acceptedAt);
    Instant deadline = acceptedAt.atZone(Constants.ZONEID).toInstant().plus(Duration.ofHours(12));
    Uploads completed = upload(UploadsStatusEnum.COMPLETED);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(completed);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, completed, List.of())).thenReturn(file(COMPLETED));

    collector(1, deadline.minusNanos(1)).collect(pending);

    verify(discardFileServiceMock).downloadDiscardFiles(file(COMPLETED));
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock, times(2)).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, completed, List.of());
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
  }

  @ParameterizedTest
  @EnumSource(value = Month.class, names = {"JANUARY", "JULY"})
  void givenApplicationTimeAtDeadlineWhenCollectThenTimesOutWithoutPolling(Month month) {
    MigrationFileExecution pending = file(WAITING_PU);
    LocalDateTime acceptedAt = LocalDateTime.of(2026, month, 18, 12, 0);
    pending.setUploadCompletedAt(acceptedAt);
    Instant deadline = acceptedAt.atZone(Constants.ZONEID).toInstant().plus(Duration.ofHours(12));
    String message = "Timed out waiting for PU transfer outcome for upload 42";
    expectFailure("TRANSFER_OUTCOME_ERROR", message);
    TransferOutcomeCollector collector = collector(1, deadline);

    IllegalStateException failure = assertThrows(IllegalStateException.class, () -> collector.collect(pending));

    assertEquals(message, failure.getMessage());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message);
    verifyNoInteractions(puMigrationServiceMock);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"COMPLETED", "WARNING"})
  void givenTerminalFileWhenCollectThenDoesNotPollAgain(MigrationFileExecutionStatus status) {
    MigrationFileExecution file = file(status);

    collector(0, NOW).collect(file);

    verify(discardFileServiceMock).downloadDiscardFiles(file);
    verifyNoInteractions(transferOutcomeServiceMock, puMigrationServiceMock);
  }

  @Test
  void givenFailedTerminalFileWhenCollectThenPropagatesPersistedErrorWithoutPolling() {
    MigrationFileExecution failed = file(FAILED);
    failed.setUploadErrorCode("TRANSFER_OUTCOME_ERROR");
    failed.setUploadErrorMsg("Upload timed out");

    TransferOutcomeCollector collector = collector(0, NOW);
    ConflictException failure = assertThrows(ConflictException.class,
      () -> collector.collect(failed));

    assertEquals("TRANSFER_OUTCOME_ERROR", failure.getCode());
    assertEquals("Upload timed out", failure.getMessage());
    verify(discardFileServiceMock).downloadDiscardFiles(failed);
    verifyNoInteractions(transferOutcomeServiceMock, puMigrationServiceMock);
  }

  @Test
  void givenAcceptedUploadWhenCollectThenPollsUntilTransferOutcomeCompletes() {
    MigrationFileExecution pending = file(WAITING_PU);
    MigrationFileExecution completed = file(COMPLETED);
    Uploads processing = upload(UploadsStatusEnum.PROCESSING);
    Uploads done = upload(UploadsStatusEnum.COMPLETED);
    List<UploadDetails> details = List.of();
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(processing, done);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(details);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, processing, details)).thenReturn(pending);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, done, details)).thenReturn(completed);

    collector(3, NOW).collect(pending);

    verify(discardFileServiceMock).downloadDiscardFiles(completed);
    verify(puMigrationServiceMock, times(2)).getMigrationUpload(42L);
    verify(puMigrationServiceMock, times(3)).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, processing, details);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, done, details);
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
  }

  @Test
  void givenExpiredAcceptedUploadWhenCollectThenTimesOutWithoutAnotherRemoteCall() {
    MigrationFileExecution pending = file(WAITING_PU);
    expectFailure("TRANSFER_OUTCOME_ERROR", "Timed out waiting for PU transfer outcome for upload 42");

    TransferOutcomeCollector collector = collector(1, NOW.plus(Duration.ofHours(12)));
    IllegalStateException failure = assertThrows(IllegalStateException.class,
      () -> collector.collect(pending));

    assertEquals("Timed out waiting for PU transfer outcome for upload 42", failure.getMessage());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", failure.getMessage());
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 1})
  void givenResponseAtOrAfterDeadlineWhenCollectThenPersistsSuccess(long secondsAfterDeadline) {
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads completed = upload(UploadsStatusEnum.COMPLETED);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(completed);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, completed, List.of())).thenReturn(file(COMPLETED));

    collector(1, NOW, NOW.plus(Duration.ofHours(12)).plusSeconds(secondsAfterDeadline)).collect(pending);

    verify(discardFileServiceMock).downloadDiscardFiles(file(COMPLETED));
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock, times(2)).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, completed, List.of());
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
  }

  @ParameterizedTest
  @EnumSource(value = UploadsStatusEnum.class, names = {"PROCESSING", "COMPLETED"})
  void givenDetailsArrivingAfterDeadlineWhenCollectThenPersistsOutcomeBeforeDecidingToContinue(
    UploadsStatusEnum status) {
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads upload = upload(status);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, List.of()))
      .thenReturn(status == UploadsStatusEnum.COMPLETED ? file(COMPLETED) : pending);
    TransferOutcomeCollector collector = collector(status == UploadsStatusEnum.COMPLETED ? 1 : 2,
      NOW, NOW.plus(Duration.ofHours(12)).plusSeconds(1));
    String timeoutMessage = "Timed out waiting for PU transfer outcome for upload 42";

    if (status == UploadsStatusEnum.COMPLETED) {
      collector.collect(pending);
      verify(discardFileServiceMock).downloadDiscardFiles(file(COMPLETED));
    } else {
      expectFailure("TRANSFER_OUTCOME_ERROR", timeoutMessage);
      IllegalStateException failure = assertThrows(IllegalStateException.class, () -> collector.collect(pending));
      assertEquals(timeoutMessage, failure.getMessage());
    }

    InOrder order = inOrder(puMigrationServiceMock, transferOutcomeServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, List.of());
    if (status == UploadsStatusEnum.PROCESSING) {
      order.verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", timeoutMessage);
    } else {
      order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
      order.verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
    }
  }

  @Test
  void givenExhaustedHttpRetriesWhenCollectThenPersistsPollingFailureWithoutRetrying() {
    ResourceAccessException cause = new ResourceAccessException("PU unavailable");
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenThrow(cause);
    expectFailure("TRANSFER_OUTCOME_ERROR", "PU unavailable");

    TransferOutcomeCollector collector = collector(1, NOW);
    ResourceAccessException failure = assertThrows(ResourceAccessException.class,
      () -> collector.collect(pending));

    assertEquals("PU unavailable", failure.getMessage());
    assertSame(cause, failure);
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", failure.getMessage());
  }

  @Test
  void givenPuErrorWhenCollectThenRunsFinalDetailsPass() {
    MigrationFileExecution failed = file(FAILED);
    failed.setUploadErrorCode("TRANSFER_OUTCOME_PU_FAILED");
    failed.setUploadErrorMsg("PU rejected upload");
    Uploads upload = upload(UploadsStatusEnum.ERROR);
    MigrationFileExecution pending = file(WAITING_PU);
    List<UploadDetails> details = List.of();
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(details);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, details)).thenReturn(failed);

    TransferOutcomeCollector collector = collector(1, NOW);
    ConflictException failure = assertThrows(ConflictException.class,
      () -> collector.collect(pending));

    assertEquals("TRANSFER_OUTCOME_PU_FAILED", failure.getCode());
    assertEquals("PU rejected upload", failure.getMessage());
    verify(discardFileServiceMock).downloadDiscardFiles(failed);
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, details);
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
  }

  @Test
  void givenFinalDetailsLookupFailureWhenCollectThenFinalizesEmptySnapshotAndRethrowsOriginal() {
    MigrationFileExecution failed = file(FAILED);
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads error = upload(UploadsStatusEnum.ERROR);
    ResourceAccessException cause = new ResourceAccessException("Final PU details unavailable");
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(error);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenThrow(cause);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, error, List.of())).thenReturn(failed);
    expectFailure("TRANSFER_OUTCOME_ERROR", cause.getMessage());
    TransferOutcomeCollector collector = collector(1, NOW);

    ResourceAccessException failure = assertThrows(ResourceAccessException.class,
      () -> collector.collect(pending));

    assertSame(cause, failure);
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, error, List.of());
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", cause.getMessage());
  }

  @Test
  void givenFinalDetailsPersistenceFailureWhenCollectThenSuppressesFallbackFailure() {
    MigrationFileExecution failed = file(FAILED);
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads error = upload(UploadsStatusEnum.ERROR);
    List<UploadDetails> details = List.of(
      new UploadDetails().uploadId(42L).uploadDetailId(43L).fileName("IPA_TEST_2-organizations.csv")
        .status(IngestionFlowFileStatus.COMPLETED)
    );
    ResourceAccessException cause = new ResourceAccessException("Final PU details could not be persisted");
    IllegalStateException fallbackFailure = new IllegalStateException("Fallback finalization failed");
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(error);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(details);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, error, List.of())).thenReturn(failed);
    doThrow(cause).when(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
    doThrow(fallbackFailure).when(transferOutcomeServiceMock)
      .finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
    expectFailure("TRANSFER_OUTCOME_ERROR", cause.getMessage());
    TransferOutcomeCollector collector = collector(1, NOW);

    ResourceAccessException failure = assertThrows(ResourceAccessException.class,
      () -> collector.collect(pending));

    assertSame(cause, failure);
    assertArrayEquals(new Throwable[]{fallbackFailure}, failure.getSuppressed());
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, error, List.of());
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
    verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", cause.getMessage());
  }

  @Test
  void givenDifferentUploadResponseWhenCollectThenRejectsBeforeFetchingDetails() {
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload(UploadsStatusEnum.COMPLETED).uploadId(43L));
    expectFailure("TRANSFER_OUTCOME_INVALID_RESPONSE", "PU returned a different upload ID for upload 42");

    TransferOutcomeCollector collector = collector(1, NOW);
    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> collector.collect(pending));

    assertEquals("TRANSFER_OUTCOME_INVALID_RESPONSE", failure.getCode());
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, failure.getCode(), failure.getMessage());
  }

  @Test
  void givenUploadLookupBusinessFailureWhenCollectThenPersistsAndRethrowsOriginalFailure() {
    InvalidValueException cause = new InvalidValueException(
      "INVALID_FILE", "PU rejected upload lookup");
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenThrow(cause);
    expectFailure(cause.getCode(), cause.getMessage());

    TransferOutcomeCollector collector = collector(1, NOW);
    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> collector.collect(pending));

    assertSame(cause, failure);
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, cause.getCode(), cause.getMessage());
  }

  @Test
  void givenDetailLookupHttpFailureWhenCollectThenPersistsAndRethrowsOriginalFailure() {
    ResourceAccessException cause = new ResourceAccessException("PU details unavailable");
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload(UploadsStatusEnum.PROCESSING));
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenThrow(cause);
    expectFailure("TRANSFER_OUTCOME_ERROR", cause.getMessage());

    TransferOutcomeCollector collector = collector(1, NOW);
    ResourceAccessException failure = assertThrows(ResourceAccessException.class,
      () -> collector.collect(pending));

    assertSame(cause, failure);
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", cause.getMessage());
  }

  @Test
  void givenUnknownDetailFileWhenCollectThenRecordsTransferOutcomeErrorAndPreservesCause() {
    Uploads upload = upload(UploadsStatusEnum.COMPLETED);
    InvalidValueException cause = new InvalidValueException(
      "TRANSFER_OUTCOME_INVALID_RESPONSE", "PU returned a file not present in the export: unknown.csv");
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, List.of())).thenThrow(cause);
    expectFailure(cause.getCode(), cause.getMessage());

    TransferOutcomeCollector collector = collector(1, NOW);
    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> collector.collect(pending));

    assertEquals("TRANSFER_OUTCOME_INVALID_RESPONSE", failure.getCode());
    assertSame(cause, failure);
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, List.of());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, failure.getCode(), failure.getMessage());
  }

  @Test
  void givenInterruptedWaitWhenCollectThenRestoresInterruptFlagAndFailsExplicitly() {
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads upload = upload(UploadsStatusEnum.PROCESSING);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, List.of())).thenReturn(pending);
    expectFailure("TRANSFER_OUTCOME_ERROR", "Interrupted while collecting transfer outcome for upload 42");
    TransferOutcomeCollector collector = collector(2, NOW);
    Thread.currentThread().interrupt();
    try {
      IllegalStateException failure = assertThrows(IllegalStateException.class,
        () -> collector.collect(pending));

      assertEquals("Interrupted while collecting transfer outcome for upload 42", failure.getMessage());
      assertInstanceOf(InterruptedException.class, failure.getCause());
      assertTrue(Thread.currentThread().isInterrupted());
      verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", failure.getMessage());
    } finally {
      Thread.interrupted();
    }
    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, List.of());
  }

  @Test
  void givenFailurePersistenceErrorWhenCollectThenPreservesOriginalFailureAndCause() {
    MigrationFileExecution pending = file(WAITING_PU);
    DataAccessResourceFailureException persistenceFailure = new DataAccessResourceFailureException("DB unavailable");
    String message = "Timed out waiting for PU transfer outcome for upload 42";
    doThrow(persistenceFailure).when(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message);

    TransferOutcomeCollector collector = collector(1, NOW.plus(Duration.ofHours(12)));
    IllegalStateException failure = assertThrows(IllegalStateException.class,
      () -> collector.collect(pending));

    assertEquals(message, failure.getMessage());
    assertArrayEquals(new Throwable[]{persistenceFailure}, failure.getSuppressed());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message);
  }

  @Test
  void givenTerminalFileReturnedByMarkFailedWhenCollectThenStillPropagatesOriginalFailure() {
    MigrationFileExecution pending = file(WAITING_PU);
    String message = "Timed out waiting for PU transfer outcome for upload 42";
    when(transferOutcomeServiceMock.markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message)).thenReturn(file(COMPLETED));

    TransferOutcomeCollector collector = collector(1, NOW.plus(Duration.ofHours(12)));

    IllegalStateException failure = assertThrows(IllegalStateException.class,
      () -> collector.collect(pending));

    assertEquals(message, failure.getMessage());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message);
  }

  @Test
  void givenPersistedPuFailureAtTimeoutWhenCollectThenPreservesOriginalFailure() {
    MigrationFileExecution failed = file(FAILED);
    failed.setUploadErrorCode("TRANSFER_OUTCOME_PU_FAILED");
    failed.setUploadErrorMsg("PU rejected upload");
    MigrationFileExecution pending = file(WAITING_PU);
    String message = "Timed out waiting for PU transfer outcome for upload 42";
    when(transferOutcomeServiceMock.markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message)).thenReturn(failed);

    TransferOutcomeCollector collector = collector(1, NOW.plus(Duration.ofHours(12)));
    IllegalStateException failure = assertThrows(IllegalStateException.class,
      () -> collector.collect(pending));

    assertEquals(message, failure.getMessage());
    assertNull(failure.getCause());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message);
  }

  @Test
  void givenConflictingOutcomeWhenCollectThenRecordsAndPropagatesOriginalConflict() {
    Uploads upload = upload(UploadsStatusEnum.PROCESSING);
    ConflictException cause = new ConflictException(
      "TRANSFER_OUTCOME_CONFLICT", "PU upload status regressed for file " + FILE_ID);
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, List.of()))
      .thenThrow(cause);
    expectFailure(cause.getCode(), cause.getMessage());

    TransferOutcomeCollector collector = collector(1, NOW);

    assertSame(cause, assertThrows(ConflictException.class, () -> collector.collect(pending)));

    verify(puMigrationServiceMock).getMigrationUpload(42L);
    verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, List.of());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, cause.getCode(), cause.getMessage());
  }

  @Test
  void givenMissingAcceptanceTimestampWhenCollectThenFailsBeforePolling() {
    MigrationFileExecution file = file(WAITING_PU);
    file.setUploadCompletedAt(null);
    String message = "Transfer outcome requires a positive uploadId and uploadCompletedAt";
    expectFailure("TRANSFER_OUTCOME_INVALID_RESPONSE", message);

    TransferOutcomeCollector collector = collector(0, NOW);
    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> collector.collect(file));

    assertEquals("TRANSFER_OUTCOME_INVALID_RESPONSE", failure.getCode());
    verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_INVALID_RESPONSE", message);
  }

  @Test
  void givenUploadedAndProcessingUploadWhenCollectThenFetchesDetailsFromProcessing() {
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads uploaded = upload(UploadsStatusEnum.UPLOADED);
    Uploads processing = upload(UploadsStatusEnum.PROCESSING);
    Uploads completed = upload(UploadsStatusEnum.COMPLETED);
    List<UploadDetails> details = List.of(new UploadDetails().uploadId(42L).uploadDetailId(43L));
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(uploaded, processing, completed);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, uploaded, List.of())).thenReturn(pending);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, processing, details)).thenReturn(pending);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(details);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, completed, details)).thenReturn(file(COMPLETED));

    collector(5, NOW).collect(pending);

    InOrder order = inOrder(transferOutcomeServiceMock, puMigrationServiceMock, discardFileServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, uploaded, List.of());
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, processing, details);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, completed, details);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
    order.verify(discardFileServiceMock).downloadDiscardFiles(file(COMPLETED));
  }

  @Test
  void givenAlreadyCompletedUploadWhenCollectThenFetchesDetailsWithoutObservingProcessing() {
    Uploads completed = upload(UploadsStatusEnum.COMPLETED);
    List<UploadDetails> details = List.of(new UploadDetails().uploadId(42L).uploadDetailId(43L));
    MigrationFileExecution pending = file(WAITING_PU);
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(completed);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(details);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, completed, details)).thenReturn(file(COMPLETED));

    collector(1, NOW).collect(pending);

    InOrder order = inOrder(transferOutcomeServiceMock, puMigrationServiceMock, discardFileServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, completed, details);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
    order.verify(discardFileServiceMock).downloadDiscardFiles(file(COMPLETED));
  }

  @ParameterizedTest
  @EnumSource(value = UploadsStatusEnum.class, names = {"UPLOADED", "PROCESSING"})
  void givenPendingUploadThenPuErrorWhenCollectThenFetchesFinalDetails(UploadsStatusEnum status) {
    MigrationFileExecution pending = file(WAITING_PU);
    MigrationFileExecution failed = file(FAILED);
    failed.setUploadErrorCode("TRANSFER_OUTCOME_PU_FAILED");
    failed.setUploadErrorMsg("PU rejected upload");
    Uploads initial = upload(status);
    Uploads error = upload(UploadsStatusEnum.ERROR);
    List<UploadDetails> finalDetails = List.of(
      new UploadDetails().uploadId(42L).uploadDetailId(43L).fileName("IPA_TEST_2-organizations.csv")
        .status(IngestionFlowFileStatus.COMPLETED)
    );
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(initial, error);
    if (status == UploadsStatusEnum.PROCESSING) {
      when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of()).thenReturn(finalDetails);
    } else {
      when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(finalDetails);
    }
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, initial, List.of())).thenReturn(pending);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, error, List.of())).thenReturn(failed);
    TransferOutcomeCollector collector = collector(3, NOW);

    ConflictException failure = assertThrows(ConflictException.class,
      () -> collector.collect(pending));

    assertEquals("TRANSFER_OUTCOME_PU_FAILED", failure.getCode());
    assertEquals("PU rejected upload", failure.getMessage());
    InOrder order = inOrder(transferOutcomeServiceMock, puMigrationServiceMock, discardFileServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    if (status == UploadsStatusEnum.PROCESSING) {
      order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    }
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, initial, List.of());
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, error, List.of());
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, finalDetails);
    order.verify(discardFileServiceMock).downloadDiscardFiles(failed);
  }

  @ParameterizedTest
  @EnumSource(value = UploadsStatusEnum.class, names = {"UPLOADED", "PROCESSING"})
  void givenPendingUploadAtDeadlineWhenCollectThenTimesOutWhilePollingStatus(UploadsStatusEnum status) {
    MigrationFileExecution pending = file(WAITING_PU);
    Uploads upload = upload(status);
    String message = "Timed out waiting for PU transfer outcome for upload 42";
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    if (status == UploadsStatusEnum.PROCESSING) {
      when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    }
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, List.of())).thenReturn(pending);
    when(transferOutcomeServiceMock.markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message)).thenReturn(file(FAILED));
    TransferOutcomeCollector collector = collector(2, NOW, NOW.plus(Duration.ofHours(12)));

    IllegalStateException failure = assertThrows(IllegalStateException.class,
      () -> collector.collect(pending));

    assertEquals(message, failure.getMessage());
    InOrder order = inOrder(transferOutcomeServiceMock, puMigrationServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    if (status == UploadsStatusEnum.PROCESSING) {
      order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    }
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, List.of());
    order.verify(transferOutcomeServiceMock).markFailed(FILE_ID, "TRANSFER_OUTCOME_ERROR", message);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"COMPLETED", "WARNING", "FAILED"})
  void givenTerminalPuOutcomeWhenCollectThenDownloadsDiscardsAfterRecordingOutcome(MigrationFileExecutionStatus status) {
    MigrationFileExecution pending = file(WAITING_PU);
    MigrationFileExecution outcome = file(status);
    Uploads upload = upload(UploadsStatusEnum.COMPLETED);
    List<UploadDetails> details = List.of();
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(details);
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, details)).thenReturn(outcome);
    TransferOutcomeCollector collector = collector(1, NOW);

    if (status == FAILED) {
      assertThrows(ConflictException.class, () -> collector.collect(pending));
    } else {
      collector.collect(pending);
    }

    InOrder order = inOrder(puMigrationServiceMock, transferOutcomeServiceMock, discardFileServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, details);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, details);
    order.verify(discardFileServiceMock).downloadDiscardFiles(outcome);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"COMPLETED", "WARNING", "FAILED"})
  void givenDiscardDownloadFailureWhenCollectThenPreservesPuOutcomeAndPropagatesFailure(
    MigrationFileExecutionStatus status
  ) {
    MigrationFileExecution pending = file(WAITING_PU);
    MigrationFileExecution outcome = file(status);
    String errorCode = status == FAILED ? "TRANSFER_OUTCOME_PU_FAILED" : null;
    String errorMessage = status == FAILED ? "PU rejected upload" : null;
    outcome.setUploadErrorCode(errorCode);
    outcome.setUploadErrorMsg(errorMessage);
    Uploads upload = upload(UploadsStatusEnum.COMPLETED);
    ResourceAccessException cause = new ResourceAccessException("Discard download unavailable");
    when(puMigrationServiceMock.getMigrationUpload(42L)).thenReturn(upload);
    when(puMigrationServiceMock.getMigrationUploadDetails(42L)).thenReturn(List.of());
    when(transferOutcomeServiceMock.recordTransferOutcome(FILE_ID, upload, List.of())).thenReturn(outcome);
    doThrow(cause).when(discardFileServiceMock).downloadDiscardFiles(outcome);
    TransferOutcomeCollector collector = collector(1, NOW);

    assertSame(cause, assertThrows(ResourceAccessException.class, () -> collector.collect(pending)));

    assertEquals(status, outcome.getStatus());
    assertEquals(errorCode, outcome.getUploadErrorCode());
    assertEquals(errorMessage, outcome.getUploadErrorMsg());
    InOrder order = inOrder(puMigrationServiceMock, transferOutcomeServiceMock, discardFileServiceMock);
    order.verify(puMigrationServiceMock).getMigrationUpload(42L);
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).recordTransferOutcome(FILE_ID, upload, List.of());
    order.verify(puMigrationServiceMock).getMigrationUploadDetails(42L);
    order.verify(transferOutcomeServiceMock).finalizeTerminalTransferOutcomeDetails(FILE_ID, List.of());
    order.verify(discardFileServiceMock).downloadDiscardFiles(outcome);
  }

  @Test
  void givenTerminalReplayAndDiscardFailureWhenCollectThenDoesNotPollOrChangeOutcome() {
    MigrationFileExecution outcome = file(WARNING);
    ResourceAccessException cause = new ResourceAccessException("Discard download unavailable");
    doThrow(cause).when(discardFileServiceMock).downloadDiscardFiles(outcome);
    TransferOutcomeCollector collector = collector(0, NOW);

    assertSame(cause, assertThrows(ResourceAccessException.class, () -> collector.collect(outcome)));

    assertEquals(WARNING, outcome.getStatus());
    verify(discardFileServiceMock).downloadDiscardFiles(outcome);
  }

  private TransferOutcomeCollector collector(int expectedTimeReads, Instant now, Instant... followingTimes) {
    this.expectedTimeReads = expectedTimeReads;
    currentTimeMock = mockStatic(Instant.class);
    // Keep JDK factories real for deadline arithmetic and logging timestamps.
    currentTimeMock.when(() -> Instant.ofEpochSecond(anyLong(), anyLong())).thenCallRealMethod();
    currentTimeMock.when(() -> Instant.ofEpochSecond(anyLong())).thenCallRealMethod();
    currentTimeMock.when(() -> Instant.ofEpochMilli(anyLong())).thenCallRealMethod();
    currentTimeMock.when(() -> Instant.from(any(TemporalAccessor.class))).thenCallRealMethod();
    currentTimeMock.<Instant>when(Instant::now).thenReturn(now, followingTimes);
    return new TransferOutcomeCollector(transferOutcomeServiceMock, puMigrationServiceMock,
      new MigrationFileExecutionTransferOutcomeValidator(),
      new TransferOutcomePollingProperties(Duration.ofSeconds(1), Duration.ofHours(12)), discardFileServiceMock);
  }

  private void expectFailure(String code, String message) {
    when(transferOutcomeServiceMock.markFailed(FILE_ID, code, message)).thenReturn(file(FAILED));
  }

  private MigrationFileExecution file(MigrationFileExecutionStatus status) {
    return MigrationFileExecution.builder().id(FILE_ID).migrationId(MIGRATION_ID).fileType(FILE_TYPE)
      .status(status).uploadId(42L).uploadCompletedAt(ACCEPTED_AT).build();
  }

  private Uploads upload(UploadsStatusEnum status) {
    return new Uploads().uploadId(42L).status(status);
  }
}
