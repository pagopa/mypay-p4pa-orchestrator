package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.ArchiveFile;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionAcceptedResponse;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionRequest;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionFilters;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionStatus;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionStatusResponse;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties.Defaults;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties.Timeouts;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.PeriodDto;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.utils.Constants;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.Month;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AbstractMigrationExportOperationTest {

  private static final UUID MIGRATION_ID = UUID.randomUUID();
  private static final UUID FILE_EXECUTION_ID = UUID.randomUUID();
  private static final MigrationFileType FILE_TYPE = MigrationFileType.DEBT_POSITIONS_TYPE;
  private static final String EXTRACTION_ID = "extract-123";
  private static final String EXTRACTOR_ERROR = "EXTRACTOR_ERROR";
  private static final LocalDateTime COMPLETED_AT = LocalDateTime.of(
    2026, Month.OCTOBER, 28, 12, 0
  );
  private static final ExtractionRequest EXTRACTION_REQUEST =
    new ExtractionRequest(List.of("IPA1"), FILE_TYPE, null,
      new ExtractionFilters(null, LocalDate.of(2026, Month.JANUARY, 3)
        .atStartOfDay(Constants.ZONEID).toOffsetDateTime(), null));

  @Mock
  private ExtractorService extractorServiceMock;
  @Mock
  private MigrationFileExecutionExportService migrationFileExecutionServiceMock;

  private AbstractMigrationExportOperation operation;
  @BeforeEach
  void setUp() {
    operation = operation(Duration.ofSeconds(10), Duration.ofMinutes(30), Map.of());
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(extractorServiceMock, migrationFileExecutionServiceMock);
  }

  @Test
  void givenPendingFileWhenExecuteThenSubmitsPollsAndPersistsCompletion() {
    MigrationRequestDto request = request();
    List<ArchiveFile> archives = List.of(
      new ArchiveFile(" archive/export-1.zip ", List.of("part-1.csv")),
      new ArchiveFile("archive/export-2.zip", List.of("part-2.csv"))
    );
    givenFileExecution(MigrationFileExecutionStatus.PENDING, null);
    when(extractorServiceMock.createExtraction(EXTRACTION_REQUEST))
      .thenReturn(new ExtractionAcceptedResponse(EXTRACTION_ID));
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.NEW, List.of()),
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.RUNNING, List.of()),
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, archives)
    );

    operation.execute(request);

    InOrder calls = inOrder(migrationFileExecutionServiceMock, extractorServiceMock);
    calls.verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    calls.verify(migrationFileExecutionServiceMock).markExporting(
      eq(FILE_EXECUTION_ID), isA(LocalDateTime.class)
    );
    calls.verify(extractorServiceMock).createExtraction(EXTRACTION_REQUEST);
    calls.verify(migrationFileExecutionServiceMock).recordExtractionAccepted(FILE_EXECUTION_ID, EXTRACTION_ID);
    calls.verify(extractorServiceMock, times(3)).getExtractionStatus(EXTRACTION_ID);
    calls.verify(migrationFileExecutionServiceMock).markExported(
      FILE_EXECUTION_ID,
      archives,
      COMPLETED_AT
    );
  }

  @Test
  void givenPendingFileWhenExecuteThenUsesItsId() {
    UUID selectedId = UUID.randomUUID();
    MigrationFileExecution selected = selectedFile(selectedId, MIGRATION_ID, FILE_TYPE,
      MigrationFileExecutionStatus.PENDING, null);
    when(migrationFileExecutionServiceMock.ensurePending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);
    when(extractorServiceMock.createExtraction(EXTRACTION_REQUEST))
      .thenReturn(new ExtractionAcceptedResponse(EXTRACTION_ID));
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, List.of())
    );

    operation.execute(request());

    InOrder calls = inOrder(migrationFileExecutionServiceMock, extractorServiceMock);
    calls.verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    calls.verify(migrationFileExecutionServiceMock).markExporting(eq(selectedId), isA(LocalDateTime.class));
    calls.verify(extractorServiceMock).createExtraction(EXTRACTION_REQUEST);
    calls.verify(migrationFileExecutionServiceMock).recordExtractionAccepted(selectedId, EXTRACTION_ID);
    calls.verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    calls.verify(migrationFileExecutionServiceMock).markExported(selectedId, List.of(), COMPLETED_AT);
  }

  @Test
  void givenExportingFileWhenExecuteThenResumesItsExtractionUsingItsId() {
    UUID selectedId = UUID.randomUUID();
    MigrationFileExecution selected = selectedFile(selectedId, MIGRATION_ID, FILE_TYPE,
      MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(migrationFileExecutionServiceMock.ensurePending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, List.of())
    );

    operation.execute(request());

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExported(selectedId, List.of(), COMPLETED_AT);
  }

  @Test
  void givenExportingFileWhenExecuteFailsThenMarksItsIdFailed() {
    UUID selectedId = UUID.randomUUID();
    MigrationFileExecution selected = selectedFile(selectedId, MIGRATION_ID, FILE_TYPE,
      MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    ResourceAccessException failure = new ResourceAccessException("status unavailable");
    MigrationRequestDto request = request();
    when(migrationFileExecutionServiceMock.ensurePending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenThrow(failure);

    assertSame(failure, assertThrows(
      ResourceAccessException.class, () -> operation.execute(request)));

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(selectedId, EXTRACTOR_ERROR, failure.getMessage());
  }

  @Test
  void givenSelectedExportedFileWhenExecuteThenDoesNotSubmitAgain() {
    MigrationFileExecution selected = selectedFile(UUID.randomUUID(), MIGRATION_ID, FILE_TYPE,
      MigrationFileExecutionStatus.EXPORTED, EXTRACTION_ID);
    when(migrationFileExecutionServiceMock.ensurePending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);

    operation.execute(request());
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
  }

  @Test
  void givenSelectedFailedFileWhenExecuteThenRejectsExecution() {
    MigrationFileExecution selected = selectedFile(UUID.randomUUID(), MIGRATION_ID, FILE_TYPE,
      MigrationFileExecutionStatus.FAILED, EXTRACTION_ID);
    MigrationRequestDto request = request();
    when(migrationFileExecutionServiceMock.ensurePending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);

    IllegalStateException failure = assertThrows(
      IllegalStateException.class, () -> operation.execute(request));

    assertTrue(failure.getMessage().contains("already FAILED"));
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
  }

  @ParameterizedTest
  @MethodSource("mismatchedSelectedFiles")
  void givenMismatchedSelectedFileWhenExecuteThenFailsBeforeExternalCalls(
    UUID migrationId, MigrationFileType fileType) {
    MigrationFileExecution selected = selectedFile(UUID.randomUUID(), migrationId, fileType,
      MigrationFileExecutionStatus.PENDING, null);
    MigrationRequestDto request = request().orchestrationMode(OrchestrationMode.REJECTS_ONLY);
    when(migrationFileExecutionServiceMock.createPending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);

    IllegalArgumentException failure = assertThrows(
      IllegalArgumentException.class, () -> operation.execute(request));

    assertEquals("File execution does not match the migration and file type", failure.getMessage());
    verify(migrationFileExecutionServiceMock).createPending(MIGRATION_ID, FILE_TYPE);
  }

  @Test
  void givenSelectedFileWithoutIdWhenExecuteThenFailsBeforeExternalCalls() {
    MigrationFileExecution selected = selectedFile(null, MIGRATION_ID, FILE_TYPE,
      MigrationFileExecutionStatus.PENDING, null);
    MigrationRequestDto request = request().orchestrationMode(OrchestrationMode.REJECTS_ONLY);
    when(migrationFileExecutionServiceMock.createPending(MIGRATION_ID, FILE_TYPE)).thenReturn(selected);

    NullPointerException failure = assertThrows(
      NullPointerException.class, () -> operation.execute(request));

    assertEquals("File execution ID is required", failure.getMessage());
    verify(migrationFileExecutionServiceMock).createPending(MIGRATION_ID, FILE_TYPE);
  }

  @Test
  void givenRequestWithoutMigrationIdWhenExecuteThenFailsBeforeExternalCalls() {
    MigrationFileExecution selected = selectedFile(UUID.randomUUID(), null, FILE_TYPE,
      MigrationFileExecutionStatus.PENDING, null);
    MigrationRequestDto request = request().migrationId(null).orchestrationMode(OrchestrationMode.REJECTS_ONLY);
    when(migrationFileExecutionServiceMock.createPending(null, FILE_TYPE)).thenReturn(selected);

    NullPointerException failure = assertThrows(
      NullPointerException.class, () -> operation.execute(request));

    assertEquals("Migration ID is required", failure.getMessage());
    verify(migrationFileExecutionServiceMock).createPending(null, FILE_TYPE);
  }

  @Test
  void givenResolvedDeltaRequestWhenExecuteThenPassesExactLowerAndExclusiveUpperTimestamps() {
    OffsetDateTime from = LocalDateTime.of(2026, Month.JULY, 2, 12, 30, 45, 123456000)
      .atZone(Constants.ZONEID).toOffsetDateTime();
    OffsetDateTime to = from.plusHours(1).plusNanos(1000);
    MigrationRequestDto request = request().orchestrationMode(OrchestrationMode.DELTA)
      .period(new PeriodDto(from, to));
    ExtractionRequest expected = new ExtractionRequest(List.of("IPA1"), FILE_TYPE, from,
      new ExtractionFilters(from, to, null));
    givenFileExecution(MigrationFileExecutionStatus.PENDING, null);
    when(extractorServiceMock.createExtraction(expected)).thenReturn(new ExtractionAcceptedResponse(EXTRACTION_ID));
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, List.of())
    );

    operation.execute(request);

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionServiceMock).markExporting(eq(FILE_EXECUTION_ID), isA(LocalDateTime.class));
    verify(extractorServiceMock).createExtraction(expected);
    verify(migrationFileExecutionServiceMock).recordExtractionAccepted(FILE_EXECUTION_ID, EXTRACTION_ID);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExported(FILE_EXECUTION_ID, List.of(), COMPLETED_AT);
  }

  @Test
  void givenFullWindowWhenExecuteThenPassesBoundsWithoutLastExtractionDate() {
    OffsetDateTime from = LocalDateTime.of(2026, Month.JANUARY, 1, 10, 15, 30, 654321000)
      .atZone(Constants.ZONEID).toOffsetDateTime();
    OffsetDateTime to = from.plusHours(2);
    MigrationRequestDto request = request().period(new PeriodDto(from, to));
    ExtractionRequest expected = new ExtractionRequest(List.of("IPA1"), FILE_TYPE, null,
      new ExtractionFilters(from, to, null));
    givenFileExecution(MigrationFileExecutionStatus.PENDING, null);
    when(extractorServiceMock.createExtraction(expected)).thenReturn(new ExtractionAcceptedResponse(EXTRACTION_ID));
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, List.of())
    );

    operation.execute(request);

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionServiceMock).markExporting(eq(FILE_EXECUTION_ID), isA(LocalDateTime.class));
    verify(extractorServiceMock).createExtraction(expected);
    verify(migrationFileExecutionServiceMock).recordExtractionAccepted(FILE_EXECUTION_ID, EXTRACTION_ID);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExported(FILE_EXECUTION_ID, List.of(), COMPLETED_AT);
  }

  @ParameterizedTest
  @EnumSource(value = OrchestrationMode.class, names = {"FULL", "DELTA"})
  void givenUnresolvedRequestWhenExecuteThenFailsWithoutSubmittingOrRecalculatingBounds(OrchestrationMode mode) {
    MigrationRequestDto request = request().orchestrationMode(mode).period(null);
    givenFileExecution(MigrationFileExecutionStatus.PENDING, null);

    NullPointerException failure = assertThrows(NullPointerException.class, () -> operation.execute(request));

    assertEquals("Resolved extraction period is required", failure.getMessage());
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionServiceMock).markExporting(eq(FILE_EXECUTION_ID), isA(LocalDateTime.class));
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, failure.getMessage());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void givenRejectsOnlyWhenExecuteThenPassesLogicalKeyAndOptionalPeriod(boolean periodPresent) {
    MigrationRequestDto request = request().orchestrationMode(OrchestrationMode.REJECTS_ONLY).logicalKey("key-1");
    if (!periodPresent) {
      request.setPeriod(null);
    }
    PeriodDto period = request.getPeriod();
    ExtractionRequest expected = new ExtractionRequest(List.of("IPA1"), FILE_TYPE, null,
      new ExtractionFilters(period == null ? null : period.getFromDate(),
        period == null ? null : period.getToDate(), "key-1"));
    when(migrationFileExecutionServiceMock.createPending(MIGRATION_ID, FILE_TYPE))
      .thenReturn(selectedFile(FILE_EXECUTION_ID, MIGRATION_ID, FILE_TYPE, MigrationFileExecutionStatus.PENDING, null));
    when(extractorServiceMock.createExtraction(expected)).thenReturn(new ExtractionAcceptedResponse(EXTRACTION_ID));
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, List.of()));

    operation.execute(request);

    verify(migrationFileExecutionServiceMock).createPending(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionServiceMock).markExporting(eq(FILE_EXECUTION_ID), isA(LocalDateTime.class));
    verify(extractorServiceMock).createExtraction(expected);
    verify(migrationFileExecutionServiceMock).recordExtractionAccepted(FILE_EXECUTION_ID, EXTRACTION_ID);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExported(FILE_EXECUTION_ID, List.of(), COMPLETED_AT);
  }

  @Test
  void givenExportedFileWhenExecuteThenDoesNotSubmitOrPoll() {
    givenFileExecution(MigrationFileExecutionStatus.EXPORTED, EXTRACTION_ID);

    operation.execute(request());

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
  }

  @ParameterizedTest
  @MethodSource("nonRunnableFileStatuses")
  void givenNonRunnableFileStatusWhenExecuteThenRejectsExecution(MigrationFileExecutionStatus fileStatus,
                                                                 String message) {
    MigrationRequestDto request = request();

    givenFileExecution(fileStatus, EXTRACTION_ID);

    IllegalStateException failure = assertThrows(
      IllegalStateException.class,
      () -> operation.execute(request)
    );

    assertTrue(failure.getMessage().contains(message));
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
  }

  @Test
  void givenAcceptedExtractionWhenExecuteThenResumesWithoutPostingAgain() {
    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, List.of())
    );

    operation.execute(request().orchestrationMode(OrchestrationMode.DELTA).period(null));

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExported(
      FILE_EXECUTION_ID, List.of(), COMPLETED_AT
    );
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = " ")
  void givenExportingFileWithoutAcceptedIdWhenExecuteThenFailsClosed(String extractionId) {
    MigrationRequestDto request = request();

    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, extractionId);

    assertThrows(IllegalStateException.class, () -> operation.execute(request));

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
  }

  @ParameterizedTest
  @MethodSource("invalidAcceptedResponses")
  void givenInvalidAcceptedResponseWhenExecuteThenMarksFileFailed(ExtractionAcceptedResponse accepted) {
    MigrationRequestDto request = request();

    givenFileExecution(MigrationFileExecutionStatus.PENDING, null);
    when(extractorServiceMock.createExtraction(EXTRACTION_REQUEST)).thenReturn(accepted);

    IllegalStateException failure = assertThrows(
      IllegalStateException.class,
      () -> operation.execute(request)
    );

    assertEquals("Extractor returned an invalid accepted extraction ID", failure.getMessage());
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionServiceMock).markExporting(
      eq(FILE_EXECUTION_ID), isA(LocalDateTime.class)
    );
    verify(extractorServiceMock).createExtraction(EXTRACTION_REQUEST);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, failure.getMessage()
    );
  }

  @Test
  void givenSubmissionFailureWhenExecuteThenMarksFileFailedAndPropagates() {
    ResourceAccessException failure = new ResourceAccessException("connection failed");
    MigrationRequestDto request = request();

    givenFileExecution(MigrationFileExecutionStatus.PENDING, null);
    when(extractorServiceMock.createExtraction(EXTRACTION_REQUEST)).thenThrow(failure);

    assertSame(failure, assertThrows(
      ResourceAccessException.class,
      () -> operation.execute(request)
    ));

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionServiceMock).markExporting(
      eq(FILE_EXECUTION_ID), isA(LocalDateTime.class)
    );
    verify(extractorServiceMock).createExtraction(EXTRACTION_REQUEST);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, failure.getMessage()
    );
  }

  @ParameterizedTest
  @MethodSource("invalidStatuses")
  void givenInvalidExtractorStatusWhenExecuteThenMarksFileFailed(ExtractionStatusResponse response,
                                                                 Class<? extends RuntimeException> exceptionType,
                                                                 String expectedExceptionMessage,
                                                                 String expectedFailureMessage) {
    MigrationRequestDto request = request();
    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(response);

    RuntimeException failure = assertThrows(
      exceptionType,
      () -> operation.execute(request)
    );

    if (expectedExceptionMessage != null) {
      assertEquals(expectedExceptionMessage, failure.getMessage());
    }
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID,
      EXTRACTOR_ERROR,
      expectedFailureMessage == null ? failure.getMessage() : expectedFailureMessage
    );
  }

  @Test
  void givenInvalidArchivesWhenExecuteThenPropagatesValidationFailureAndMarksFileFailed() {
    MigrationRequestDto request = request();
    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenReturn(
      newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.COMPLETED, null)
    );
    InvalidValueException failure = new InvalidValueException(
      "EXTRACTOR_INVALID_FILE_DETAILS", "Extractor returned an invalid archive list"
    );
    when(migrationFileExecutionServiceMock.markExported(FILE_EXECUTION_ID, null, COMPLETED_AT))
      .thenThrow(failure);

    assertSame(failure, assertThrows(InvalidValueException.class, () -> operation.execute(request)));

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExported(FILE_EXECUTION_ID, null, COMPLETED_AT);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, failure.getMessage()
    );
  }

  @Test
  void givenStatusReadFailureWhenExecuteThenMarksFileFailedAndPropagates() {
    ResourceAccessException failure = new ResourceAccessException("status unavailable");
    MigrationRequestDto request = request();

    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenThrow(failure);

    assertSame(failure, assertThrows(
      ResourceAccessException.class,
      () -> operation.execute(request)
    ));

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, failure.getMessage()
    );
  }

  @Test
  void givenExpiredTimeoutWhenSleepUntilNextPollThenThrowsTimeout() {
    long startedAtMillis = System.currentTimeMillis() - Duration.ofMinutes(31).toMillis();

    IllegalStateException failure = assertThrows(IllegalStateException.class, () ->
      ReflectionTestUtils.invokeMethod(operation, "sleepUntilNextPoll", startedAtMillis, EXTRACTION_ID));

    assertEquals("Timed out waiting for extraction " + EXTRACTION_ID, failure.getMessage());
  }

  @Test
  void givenFileTypeTimeoutWhenSleepUntilNextPollThenUsesOverrideInsteadOfGlobalTimeout() {
    operation = operation(Duration.ofSeconds(1100), Duration.ofHours(4), Map.of(FILE_TYPE, Duration.ofMinutes(30)));
    long startedAtMillis = System.currentTimeMillis() - Duration.ofMinutes(31).toMillis();

    IllegalStateException failure = assertThrows(IllegalStateException.class, () ->
      ReflectionTestUtils.invokeMethod(operation, "sleepUntilNextPoll", startedAtMillis, EXTRACTION_ID));

    assertEquals("Timed out waiting for extraction " + EXTRACTION_ID, failure.getMessage());
  }

  @Test
  void givenUnexpiredGlobalTimeoutWhenSleepUntilNextPollThenUsesGlobalTimeout() {
    operation = operation(Duration.ofSeconds(1100), Duration.ofHours(4), Map.of());
    long startedAtMillis = System.currentTimeMillis() - Duration.ofMinutes(31).toMillis();

    Thread.currentThread().interrupt();
    try {
      IllegalStateException failure = assertThrows(IllegalStateException.class, () ->
        ReflectionTestUtils.invokeMethod(operation, "sleepUntilNextPoll", startedAtMillis, EXTRACTION_ID));
      assertEquals("Interrupted while waiting for extraction " + EXTRACTION_ID, failure.getMessage());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally {
      Thread.interrupted();
    }
  }

  @ParameterizedTest
  @MethodSource("nonTerminalStatuses")
  void givenInterruptedStatusWaitWhenExecuteThenRestoresInterruptAndMarksFileFailed(ExtractionStatus status) {
    MigrationRequestDto request = request();

    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenAnswer(invocation -> {
      Thread.currentThread().interrupt();
      return newExtractionStatusResponse(EXTRACTION_ID, status, List.of());
    });

    try {
      IllegalStateException failure = assertThrows(
        IllegalStateException.class,
        () -> operation.execute(request)
      );

      assertEquals("Interrupted while waiting for extraction " + EXTRACTION_ID, failure.getMessage());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally {
      Thread.interrupted();
    }

    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID,
      EXTRACTOR_ERROR,
      "Interrupted while waiting for extraction " + EXTRACTION_ID
    );
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = " ")
  void givenStatusFailureWithBlankMessageAndFailurePersistenceWhenExecuteThenPreservesOriginalError(String errorMessage) {
    IllegalArgumentException failure = new IllegalArgumentException(errorMessage);
    IllegalStateException persistenceFailure = new IllegalStateException("database unavailable");
    MigrationRequestDto request = request();

    givenFileExecution(MigrationFileExecutionStatus.EXPORTING, EXTRACTION_ID);
    when(extractorServiceMock.getExtractionStatus(EXTRACTION_ID)).thenThrow(failure);
    doThrow(persistenceFailure).when(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, IllegalArgumentException.class.getSimpleName()
    );

    IllegalArgumentException thrown = assertThrows(
      IllegalArgumentException.class,
      () -> operation.execute(request)
    );

    assertSame(failure, thrown);
    assertEquals(List.of(persistenceFailure), List.of(thrown.getSuppressed()));
    verify(migrationFileExecutionServiceMock).ensurePending(MIGRATION_ID, FILE_TYPE);
    verify(extractorServiceMock).getExtractionStatus(EXTRACTION_ID);
    verify(migrationFileExecutionServiceMock).markExtractionFailed(
      FILE_EXECUTION_ID, EXTRACTOR_ERROR, IllegalArgumentException.class.getSimpleName()
    );
  }

  private static Stream<Arguments> nonRunnableFileStatuses() {
    return Stream.of(
      Arguments.of(MigrationFileExecutionStatus.FAILED, "already FAILED"),
      Arguments.of(MigrationFileExecutionStatus.COMPLETED, "from status COMPLETED")
    );
  }

  private static Stream<Arguments> mismatchedSelectedFiles() {
    return Stream.of(
      Arguments.of(UUID.randomUUID(), FILE_TYPE),
      Arguments.of(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)
    );
  }

  private static Stream<Arguments> invalidAcceptedResponses() {
    return Stream.of(
      Arguments.of((ExtractionAcceptedResponse) null),
      Arguments.of(new ExtractionAcceptedResponse(""))
    );
  }

  private static Stream<Arguments> invalidStatuses() {
    return Stream.of(
      Arguments.of(
        null,
        IllegalStateException.class,
        "Extractor returned no status for extraction " + EXTRACTION_ID,
        "Extractor returned no status for extraction " + EXTRACTION_ID
      ),
      Arguments.of(
        newExtractionStatusResponse("another-id", ExtractionStatus.COMPLETED, List.of()),
        IllegalStateException.class,
        "Extractor returned a different extraction ID for " + EXTRACTION_ID,
        "Extractor returned a different extraction ID for " + EXTRACTION_ID
      ),
      Arguments.of(
        newExtractionStatusResponse(EXTRACTION_ID, ExtractionStatus.FAILED, List.of()).error("remote failure"),
        IllegalStateException.class,
        "Extractor failed extraction " + EXTRACTION_ID + " with status FAILED: remote failure",
        "Extractor failed extraction " + EXTRACTION_ID + " with status FAILED: remote failure"
      ),
      Arguments.of(
        new ExtractionStatusResponse()
          .extractionId(EXTRACTION_ID)
          .status(ExtractionStatus.COMPLETED)
          .archiveFiles(List.of()),
        NullPointerException.class,
        null,
        null
      )
    );
  }

  private static Stream<ExtractionStatus> nonTerminalStatuses() {
    return Stream.of(ExtractionStatus.NEW, ExtractionStatus.RUNNING, null);
  }

  private AbstractMigrationExportOperation operation(Duration interval, Duration timeout,
                                                     Map<MigrationFileType, Duration> overrides) {
    return new AbstractMigrationExportOperation(
      FILE_TYPE, extractorServiceMock, migrationFileExecutionServiceMock,
      new ExtractionPollingProperties(interval, timeout,
        new Timeouts(new Defaults(Duration.ofMinutes(30), Duration.ofHours(1)), overrides))
    ) { };
  }

  private void givenFileExecution(MigrationFileExecutionStatus status, String extractionId) {
    when(migrationFileExecutionServiceMock.ensurePending(MIGRATION_ID, FILE_TYPE))
      .thenReturn(selectedFile(FILE_EXECUTION_ID, MIGRATION_ID, FILE_TYPE, status, extractionId));
  }

  private static MigrationFileExecution selectedFile(UUID id, UUID migrationId, MigrationFileType fileType,
                                                     MigrationFileExecutionStatus status, String extractionId) {
    return MigrationFileExecution.builder()
      .id(id)
      .migrationId(migrationId)
      .fileType(fileType)
      .status(status)
      .extractionId(extractionId)
      .build();
  }

  private MigrationRequestDto request() {
    return new MigrationRequestDto()
      .action(MigrationAction.EXPORT)
      .migrationId(MIGRATION_ID)
      .orchestrationMode(OrchestrationMode.FULL)
      .period(new PeriodDto(null, EXTRACTION_REQUEST.getFilters().getDateTo()))
      .ipaCodes(List.of("IPA1"))
      .fileTypesToInclude(List.of(FILE_TYPE));
  }

  private static ExtractionStatusResponse newExtractionStatusResponse(String extractionId,
                                                                      ExtractionStatus status,
                                                                      List<ArchiveFile> archiveFiles) {
    return new ExtractionStatusResponse()
      .extractionId(extractionId)
      .status(status)
      .updatedAt(OffsetDateTime.of(COMPLETED_AT, ZoneOffset.ofHours(2)))
      .archiveFiles(archiveFiles);
  }
}
