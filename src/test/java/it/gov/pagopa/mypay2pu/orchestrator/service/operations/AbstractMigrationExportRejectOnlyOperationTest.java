package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.ArchiveFile;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionAcceptedResponse;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionFilters;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionRequest;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionStatus;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionStatusResponse;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.PeriodDto;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileEncryptionService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.assessments.AssessmentsMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.assessmentsregistry.AssessmentsRegistryMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositions.DebtPositionsMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionspaid.DebtPositionsPaidMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstype.DebtPositionsTypeMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstypeorg.DebtPositionsTypeOrgMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstypeorgoperators.DebtPositionsTypeOrgOperatorsMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.organizations.OrganizationsMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.orgsilservices.OrgSilServicesMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentnotification.PaymentNotificationMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentsreporting.PaymentsReportingMyPayMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentsreporting.PaymentsReportingMyPivotMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.treasurycsvcomplete.TreasuryCsvCompleteMigrationExportRejectionOnlyOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.RejectLogicalKeyCollection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AbstractMigrationExportRejectOnlyOperationTest {
  private static final UUID MIGRATION_ID = UUID.randomUUID();
  private static final UUID PARENT_ID = UUID.randomUUID();
  private static final MigrationFileType TYPE = MigrationFileType.DEBT_POSITIONS;
  private static final OffsetDateTime FROM = OffsetDateTime.of(2026, Month.JANUARY.getValue(), 1, 0, 0, 0, 0, ZoneOffset.UTC);
  private static final OffsetDateTime TO = FROM.plusDays(2);

  @Mock private ExtractorService extractorServiceMock;
  @Mock private MigrationFileExecutionExportService exportServiceMock;
  @Mock private MigrationExecutionRepository executionRepositoryMock;
  @Mock private MigrationDiscardDetailService detailServiceMock;
  @Mock private MigrationDiscardFileService migrationDiscardFileServiceMock;

  @TempDir
  Path temporaryDirectory;
  private final CsvService csv = new CsvService(';', '"');

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(extractorServiceMock, exportServiceMock, executionRepositoryMock,
      detailServiceMock, migrationDiscardFileServiceMock);
  }

  @ParameterizedTest
  @MethodSource("mappings")
  void givenRejectCsvWhenReadRejectKeysThenCollectsExpectedKeys(MigrationFileType type, String content,
                                                                String expected) throws IOException {
    Path file = writeCsv(content);
    RejectLogicalKeyCollection keys = operation(type).readRejectKeys("IPA", file);

    assertTrue(keys.hasRows());
    assertEquals(expected, keys.format());
  }

  @Test
  void givenDebtPositionRejectCsvWithDifferentIpaWhenReadRejectKeysThenCollectsKey() throws IOException {
    RejectLogicalKeyCollection keys = operation(MigrationFileType.DEBT_POSITIONS)
      .readRejectKeys("IPA", writeCsv("Ipa Code;iud\nOTHER;IUD1\n"));

    assertTrue(keys.hasRows());
    assertEquals("IUD1", keys.format());
  }

  @ParameterizedTest
  @MethodSource("emptyOrganizationFiles")
  void givenEmptyCsvWhenReadRejectKeysThenHasNoRows(MigrationFileType type, String content)
      throws IOException {
    RejectLogicalKeyCollection keys = operation(type).readRejectKeys("IPA", writeCsv(content));

    assertFalse(keys.hasRows());
  }

  @ParameterizedTest
  @MethodSource("invalidRows")
  void givenInvalidRejectRowWhenReadRejectKeysThenFails(MigrationFileType type, String content,
                                                         String expectedCode) throws IOException {
    Path file = writeCsv(content);
    var operation = operation(type);
    var failure = assertThrows(InvalidValueException.class, () -> operation.readRejectKeys("IPA", file));

    assertEquals(expectedCode, failure.getCode());
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileType.class, names = {"PAYMENTS_REPORTING_MYPAY", "PAYMENTS_REPORTING_MYPIVOT"})
  void givenUndefinedContractWhenReadRejectKeysThenFails(MigrationFileType type) {
    var operation = operation(type);
    Path path = temporaryDirectory.resolve("reject.csv");

    var failure = assertThrows(InvalidValueException.class,
      () -> operation.readRejectKeys("IPA", path));

    assertEquals("REJECTS_ONLY_NOT_SUPPORTED", failure.getCode());
  }

  @Test
  void givenMigrationWithoutParentWhenExecuteThenQueriesSourceFilesWithoutParentGuard() {
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(MigrationExecution.builder().build()));
    when(detailServiceMock.findSourceExecutions(null, TYPE)).thenReturn(List.of());
    var operation = lifecycleOperation(TYPE);
    var request = request();

    operation.execute(request);

    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(null, TYPE);
  }

  @Test
  void givenRequestWithoutMigrationIdWhenExecuteThenRejectsBeforeRepositoryLookup() {
    var operation = lifecycleOperation(TYPE);
    var request = request().migrationId(null);

    NullPointerException failure = assertThrows(NullPointerException.class, () -> operation.execute(request));

    assertEquals("Migration ID is required for REJECTS_ONLY export", failure.getMessage());
  }

  @Test
  void givenTwoDiscardFilesWhenExecuteThenExportsEachWithItsOwnIpaAndKeys() throws IOException {
    MigrationFileExecution source = MigrationFileExecution.builder().id(UUID.randomUUID()).build();
    MigrationFileExecutionDetail first = detail("IPA1");
    first.setFileName("IPA1-source-one.csv");
    MigrationFileExecutionDetail second = detail("IPA1");
    second.setFileName("IPA1-source-two.csv");
    Path firstDirectory = Files.createDirectory(temporaryDirectory.resolve("first"));
    Path secondDirectory = Files.createDirectory(temporaryDirectory.resolve("second"));
    Path firstCsv = Files.writeString(firstDirectory.resolve("first.csv"), "Ipa Code;iud\nIPA1;A\nIPA1;A\nIPA1;B\n");
    Path secondCsv = Files.writeString(secondDirectory.resolve("second.csv"), "Ipa Code;iud\nIPA1;C\n");
    UUID firstId = UUID.randomUUID();
    UUID secondId = UUID.randomUUID();
    MigrationRequestDto request = request().period(new PeriodDto(FROM, TO)).ipaCodes(List.of("ORIGINAL"));
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(
      MigrationExecution.builder().parentExecutionId(PARENT_ID).build()));
    when(detailServiceMock.findSourceExecutions(PARENT_ID, TYPE)).thenReturn(List.of(source));
    when(detailServiceMock.findDiscardDetails(source)).thenReturn(List.of(first, second));
    when(migrationDiscardFileServiceMock.retrieveFile(source, first)).thenReturn(List.of(firstCsv));
    when(migrationDiscardFileServiceMock.retrieveFile(source, second)).thenReturn(List.of(secondCsv));
    when(exportServiceMock.createPending(MIGRATION_ID, TYPE)).thenReturn(pending(firstId), pending(secondId));
    ExtractionRequest firstRequest = new ExtractionRequest(List.of("IPA1"), TYPE, null,
      new ExtractionFilters(FROM, TO, "A,B"));
    ExtractionRequest secondRequest = new ExtractionRequest(List.of("IPA1"), TYPE, null,
      new ExtractionFilters(FROM, TO, "C"));
    when(extractorServiceMock.createExtraction(firstRequest)).thenReturn(new ExtractionAcceptedResponse("job1"));
    when(extractorServiceMock.createExtraction(secondRequest)).thenReturn(new ExtractionAcceptedResponse("job2"));
    when(extractorServiceMock.getExtractionStatus("job1")).thenReturn(completed("job1"));
    when(extractorServiceMock.getExtractionStatus("job2")).thenReturn(completed("job2"));

    lifecycleOperation(TYPE).execute(request);

    assertEquals(List.of("ORIGINAL"), request.getIpaCodes());
    assertNull(request.getLogicalKey());
    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(PARENT_ID, TYPE);
    verify(detailServiceMock).findDiscardDetails(source);
    verify(migrationDiscardFileServiceMock).retrieveFile(source, first);
    verify(migrationDiscardFileServiceMock).retrieveFile(source, second);
    assertFalse(Files.exists(firstDirectory));
    assertFalse(Files.exists(secondDirectory));
    verify(exportServiceMock, times(2)).createPending(MIGRATION_ID, TYPE);
    verify(exportServiceMock).markExporting(eq(firstId), isA(LocalDateTime.class));
    verify(exportServiceMock).markExporting(eq(secondId), isA(LocalDateTime.class));
    verify(extractorServiceMock).createExtraction(firstRequest);
    verify(extractorServiceMock).createExtraction(secondRequest);
    verify(exportServiceMock).recordExtractionAccepted(firstId, "job1");
    verify(exportServiceMock).recordExtractionAccepted(secondId, "job2");
    verify(extractorServiceMock).getExtractionStatus("job1");
    verify(extractorServiceMock).getExtractionStatus("job2");
    verify(exportServiceMock).markExported(firstId, List.of(), TO.toLocalDateTime(), first.getFileName());
    verify(exportServiceMock).markExported(secondId, List.of(), TO.toLocalDateTime(), second.getFileName());
  }

  @ParameterizedTest
  @MethodSource("invalidDiscards")
  void givenInvalidDiscardWhenExecuteThenFailsWithoutCreatingExecution(
    String ipaCode, String content, String expectedCode) throws IOException {
    MigrationFileExecution source = MigrationFileExecution.builder().id(UUID.randomUUID()).build();
    MigrationFileExecutionDetail detail = detail(ipaCode);
    Path directory = Files.createDirectory(temporaryDirectory.resolve("discard"));
    Path file = Files.writeString(directory.resolve("reject.csv"), content);
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(
      MigrationExecution.builder().parentExecutionId(PARENT_ID).build()));
    when(detailServiceMock.findSourceExecutions(PARENT_ID, TYPE)).thenReturn(List.of(source));
    when(detailServiceMock.findDiscardDetails(source)).thenReturn(List.of(detail));
    when(migrationDiscardFileServiceMock.retrieveFile(source, detail)).thenReturn(List.of(file));
    var operation = lifecycleOperation(TYPE);
    var request = request();

    InvalidValueException failure = assertThrows(InvalidValueException.class, () -> operation.execute(request));

    assertEquals(expectedCode, failure.getCode());
    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(PARENT_ID, TYPE);
    verify(detailServiceMock).findDiscardDetails(source);
    verify(migrationDiscardFileServiceMock).retrieveFile(source, detail);
    assertFalse(Files.exists(directory));
  }

  @Test
  void givenMissingSourceFileNameWhenExecuteThenFailsBeforeRetrievingDiscard() {
    MigrationFileExecution source = MigrationFileExecution.builder().id(UUID.randomUUID()).build();
    MigrationFileExecutionDetail detail = MigrationFileExecutionDetail.builder().id(UUID.randomUUID())
      .ipaCode("IPA1").build();
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(
      MigrationExecution.builder().parentExecutionId(PARENT_ID).build()));
    when(detailServiceMock.findSourceExecutions(PARENT_ID, TYPE)).thenReturn(List.of(source));
    when(detailServiceMock.findDiscardDetails(source)).thenReturn(List.of(detail));
    var operation = lifecycleOperation(TYPE);
    var request = request();

    InvalidValueException failure = assertThrows(InvalidValueException.class, () -> operation.execute(request));

    assertEquals("INVALID_REJECT_SOURCE_FILE", failure.getCode());
    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(PARENT_ID, TYPE);
    verify(detailServiceMock).findDiscardDetails(source);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileType.class,
    names = {"DEBT_POSITIONS", "PAYMENTS_REPORTING_MYPAY", "PAYMENTS_REPORTING_MYPIVOT"})
  void givenNoSourceFilesWhenExecuteThenDoesNotCreateAnExecution(MigrationFileType type) {
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(
      MigrationExecution.builder().parentExecutionId(PARENT_ID).build()));
    when(detailServiceMock.findSourceExecutions(PARENT_ID, type)).thenReturn(List.of());

    lifecycleOperation(type).execute(request());

    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(PARENT_ID, type);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileType.class, names = {"PAYMENTS_REPORTING_MYPAY", "PAYMENTS_REPORTING_MYPIVOT"})
  void givenReportingDiscardWhenExecuteThenRemainsUnsupported(MigrationFileType type) throws IOException {
    MigrationFileExecution source = MigrationFileExecution.builder().id(UUID.randomUUID()).build();
    MigrationFileExecutionDetail detail = detail("IPA1");
    Path directory = Files.createDirectory(temporaryDirectory.resolve("discard"));
    Path file = directory.resolve("reject.csv");
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(
      MigrationExecution.builder().parentExecutionId(PARENT_ID).build()));
    when(detailServiceMock.findSourceExecutions(PARENT_ID, type)).thenReturn(List.of(source));
    when(detailServiceMock.findDiscardDetails(source)).thenReturn(List.of(detail));
    when(migrationDiscardFileServiceMock.retrieveFile(source, detail)).thenReturn(List.of(file));
    var operation = lifecycleOperation(type);
    var request = request();

    InvalidValueException failure = assertThrows(InvalidValueException.class, () -> operation.execute(request));

    assertEquals("REJECTS_ONLY_NOT_SUPPORTED", failure.getCode());
    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(PARENT_ID, type);
    verify(detailServiceMock).findDiscardDetails(source);
    verify(migrationDiscardFileServiceMock).retrieveFile(source, detail);
    assertFalse(Files.exists(directory));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void givenDiscardZipWhenExecuteThenRemovesTemporaryCsvAfterReading(boolean valid) throws IOException {
    Path output = Files.createDirectory(temporaryDirectory.resolve("output"));
    Path tmp = temporaryDirectory.resolve("tmp");
    Path discards = Files.createDirectories(output.resolve("extraction").resolve("discards"));
    Path zipPath = discards.resolve("discard.zip");
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipPath))) {
      zip.putNextEntry(new ZipEntry("discard.csv"));
      zip.write(("Ipa Code;iud\n" + (valid ? "IPA1;A\n" : "")).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    var foldersProperties = new FoldersProperties(tmp.toString());
    var discardFileService = new MigrationDiscardFileService(null, new ZipFileService(10, 4096, 100),
      foldersProperties,
      new MigrationTransferProperties(new MigrationTransferProperties.Storage(output.toString())),
      new FileEncryptionService("password", false));
    MigrationFileExecution source = MigrationFileExecution.builder().id(UUID.randomUUID())
      .extractionId("extraction").build();
    MigrationFileExecutionDetail detail = MigrationFileExecutionDetail.builder().id(UUID.randomUUID())
      .ipaCode("IPA1").fileName("IPA1-source.csv").discardFileName("discard.zip").build();
    when(executionRepositoryMock.findById(MIGRATION_ID)).thenReturn(Optional.of(
      MigrationExecution.builder().parentExecutionId(PARENT_ID).build()));
    when(detailServiceMock.findSourceExecutions(PARENT_ID, TYPE)).thenReturn(List.of(source));
    when(detailServiceMock.findDiscardDetails(source)).thenReturn(List.of(detail));
    var operation = lifecycleOperation(TYPE, discardFileService);
    if (valid) {
      UUID id = UUID.randomUUID();
      when(exportServiceMock.createPending(MIGRATION_ID, TYPE)).thenReturn(pending(id));
      ExtractionRequest extractionRequest = new ExtractionRequest(List.of("IPA1"), TYPE, null,
        new ExtractionFilters(FROM, TO, "A"));
      when(extractorServiceMock.createExtraction(extractionRequest)).thenReturn(new ExtractionAcceptedResponse("job"));
      when(extractorServiceMock.getExtractionStatus("job")).thenReturn(completed("job"));

      operation.execute(request().period(new PeriodDto(FROM, TO)));

      verify(exportServiceMock).createPending(MIGRATION_ID, TYPE);
      verify(exportServiceMock).markExporting(eq(id), isA(LocalDateTime.class));
      verify(extractorServiceMock).createExtraction(extractionRequest);
      verify(exportServiceMock).recordExtractionAccepted(id, "job");
      verify(extractorServiceMock).getExtractionStatus("job");
      verify(exportServiceMock).markExported(id, List.of(), TO.toLocalDateTime(), detail.getFileName());
    } else {
      var migrationRequest = request();
      assertThrows(InvalidValueException.class, () -> operation.execute(migrationRequest));
    }
    verify(executionRepositoryMock).findById(MIGRATION_ID);
    verify(detailServiceMock).findSourceExecutions(PARENT_ID, TYPE);
    verify(detailServiceMock).findDiscardDetails(source);
    assertTrue(Files.exists(zipPath));
    assertFalse(Files.exists(discards.resolve(tmp.getFileName())));
    try (Stream<Path> entries = Files.list(tmp)) {
      assertTrue(entries.findAny().isEmpty());
    }
  }

  private AbstractMigrationExportRejectOnlyOperation lifecycleOperation(MigrationFileType type) {
    return lifecycleOperation(type, migrationDiscardFileServiceMock);
  }

  private AbstractMigrationExportRejectOnlyOperation lifecycleOperation(MigrationFileType type,
                                                                        MigrationDiscardFileService migrationDiscardFileService) {
    var polling = new ExtractionPollingProperties(Duration.ofSeconds(10), Duration.ofMinutes(30),
      new ExtractionPollingProperties.Timeouts(
        new ExtractionPollingProperties.Defaults(Duration.ofMinutes(30), Duration.ofHours(1)), null));
    return switch (type) {
      case DEBT_POSITIONS -> new DebtPositionsMigrationExportRejectionOnlyOperation(extractorServiceMock,
        exportServiceMock, polling, executionRepositoryMock, detailServiceMock, migrationDiscardFileService, csv);
      case PAYMENTS_REPORTING_MYPAY -> new PaymentsReportingMyPayMigrationExportRejectionOnlyOperation(
        extractorServiceMock, exportServiceMock, polling, executionRepositoryMock, detailServiceMock, migrationDiscardFileService);
      case PAYMENTS_REPORTING_MYPIVOT -> new PaymentsReportingMyPivotMigrationExportRejectionOnlyOperation(
        extractorServiceMock, exportServiceMock, polling, executionRepositoryMock, detailServiceMock, migrationDiscardFileService);
      default -> throw new IllegalArgumentException("Unexpected file type: " + type);
    };
  }

  private MigrationRequestDto request() {
    return new MigrationRequestDto().migrationId(MIGRATION_ID).orchestrationMode(OrchestrationMode.REJECTS_ONLY);
  }

  private static MigrationFileExecutionDetail detail(String ipaCode) {
    return MigrationFileExecutionDetail.builder().id(UUID.randomUUID()).ipaCode(ipaCode)
      .fileName(ipaCode + "-source.csv").build();
  }

  private static MigrationFileExecution pending(UUID id) {
    return MigrationFileExecution.builder().id(id).migrationId(MIGRATION_ID).fileType(TYPE)
      .status(MigrationFileExecutionStatus.PENDING).build();
  }

  private static ExtractionStatusResponse completed(String id) {
    return new ExtractionStatusResponse().extractionId(id).status(ExtractionStatus.COMPLETED)
      .updatedAt(TO).archiveFiles(List.<ArchiveFile>of());
  }

  private static Stream<Arguments> invalidDiscards() {
    return Stream.of(
      Arguments.of("IPA1", "Ipa Code;iud\n", "INVALID_REJECT_LOGICAL_KEY")
    );
  }

  private Path writeCsv(String content) throws IOException {
    return Files.writeString(temporaryDirectory.resolve("reject.csv"), content);
  }

  private AbstractMigrationExportRejectOnlyOperation operation(MigrationFileType type) {
    return switch (type) {
      case DEBT_POSITIONS -> new DebtPositionsMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case DEBT_POSITIONS_PAID -> new DebtPositionsPaidMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case DEBT_POSITIONS_TYPE -> new DebtPositionsTypeMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case DEBT_POSITIONS_TYPE_ORG -> new DebtPositionsTypeOrgMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case DEBT_POSITIONS_TYPE_ORG_OPERATORS -> new DebtPositionsTypeOrgOperatorsMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case ORGANIZATIONS -> new OrganizationsMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case ORG_SIL_SERVICES -> new OrgSilServicesMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case PAYMENT_NOTIFICATION -> new PaymentNotificationMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case ASSESSMENTS -> new AssessmentsMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case ASSESSMENTS_REGISTRY -> new AssessmentsRegistryMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case TREASURY_CSV_COMPLETE -> new TreasuryCsvCompleteMigrationExportRejectionOnlyOperation(null, null, null, null, null, null, csv);
      case PAYMENTS_REPORTING_MYPAY -> new PaymentsReportingMyPayMigrationExportRejectionOnlyOperation(null, null, null, null, null, null);
      case PAYMENTS_REPORTING_MYPIVOT -> new PaymentsReportingMyPivotMigrationExportRejectionOnlyOperation(null, null, null, null, null, null);
    };
  }

  private static Stream<Arguments> mappings() {
    return Stream.of(
      Arguments.of(MigrationFileType.DEBT_POSITIONS, "Ipa Code;iud\nIPA;IUD1\n", "IUD1"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_PAID, "Ipa Code;iuv\nIPA; IUV1 \nIPA;IUV2\nIPA;IUV1\n", "IUV1,IUV2"),
      Arguments.of(MigrationFileType.ASSESSMENTS, "Assessment code;Organization IPA code\n CODE1 ;IPA\nCODE2;IPA\n", "CODE1,CODE2"),
      Arguments.of(MigrationFileType.ASSESSMENTS_REGISTRY, "Assessment code;Organization IPA code\nCODE1;IPA\n", "CODE1"),
      Arguments.of(MigrationFileType.TREASURY_CSV_COMPLETE, "Anno Bolletta;Codice Bolletta\n2025;A\n2025;B\n2026;A\n", "2025|A,2025|B,2026|A"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE, "Debt Position Type Code;Broker CF\nTYPE;CF\n", "TYPE"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG, "Debt Position Type Code;Organization Id\nTYPE;1\n", "TYPE"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS, "Debt Position Type Code;Organization Id\nTYPE;1\n", "TYPE"),
      Arguments.of(MigrationFileType.ORGANIZATIONS, "Ipa Code\n IPA \nOTHER\nIPA\n", "IPA,OTHER"),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\n IPA ; app1 \nIPA;app2\nIPA;app1\n", "app1,app2"),
      Arguments.of(MigrationFileType.PAYMENT_NOTIFICATION, "IUV;IUD\nIUV1;IUD1\n", "IUD1")
    );
  }

  private static Stream<Arguments> invalidRows() {
    return Stream.of(
      Arguments.of(MigrationFileType.DEBT_POSITIONS_PAID, "Ipa Code;iuv\nIPA;\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.ORGANIZATIONS, "Ipa Code\nIPA\n\" \"\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.ORGANIZATIONS, "Ipa Code\nIPA\nBAD|IPA\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\nIPA;app\nOTHER;app\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\nIPA;app\nIPA;\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\nIPA;app|other\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.ASSESSMENTS, "Assessment code;Organization IPA code\nCODE1;OTHER\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.ASSESSMENTS_REGISTRY, "Assessment code;Organization IPA code\n;IPA\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE, "Debt Position Type Code;Broker CF\n;CF\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG, "Debt Position Type Code;Organization Id\n;1\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS, "Debt Position Type Code;Organization Id\n;1\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.PAYMENT_NOTIFICATION, "IUV;IUD\nIUV1;\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.TREASURY_CSV_COMPLETE, "Anno Bolletta;Codice Bolletta\n2025;A|B\n", "INVALID_REJECT_LOGICAL_KEY")
    );
  }

  private static Stream<Arguments> emptyOrganizationFiles() {
    return Stream.of(
      Arguments.of(MigrationFileType.ORGANIZATIONS, "Ipa Code\n"),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\n")
    );
  }
}
