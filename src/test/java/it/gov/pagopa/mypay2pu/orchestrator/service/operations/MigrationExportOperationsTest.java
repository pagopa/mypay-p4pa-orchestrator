package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties.Defaults;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties.Timeouts;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardDetailService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationDiscardFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.assessments.AssessmentsMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.assessmentsregistry.AssessmentsRegistryMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositions.DebtPositionsMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionspaid.DebtPositionsPaidMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstype.DebtPositionsTypeMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstypeorg.DebtPositionsTypeOrgMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.debtpositionstypeorgoperators.DebtPositionsTypeOrgOperatorsMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.organizations.OrganizationsMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.orgsilservices.OrgSilServicesMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentnotification.PaymentNotificationMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentsreporting.PaymentsReportingMyPayMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.paymentsreporting.PaymentsReportingMyPivotMigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.treasurycsvcomplete.TreasuryCsvCompleteMigrationExportOperation;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MigrationExportOperationsTest {

  @Mock
  private ExtractorService extractorServiceMock;
  @Mock
  private MigrationFileExecutionExportService fileExecutionServiceMock;
  @Mock
  private MigrationExecutionRepository executionRepositoryMock;
  @Mock
  private MigrationDiscardDetailService discardDetailServiceMock;
  @Mock
  private MigrationDiscardFileService discardFileServiceMock;
  @Mock
  private FileService fileServiceMock;

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(extractorServiceMock, fileExecutionServiceMock,
      executionRepositoryMock, discardDetailServiceMock, discardFileServiceMock, fileServiceMock);
  }

  @ParameterizedTest
  @MethodSource("operations")
  void givenExportBeanWhenExecuteThenUsesConfiguredFileType(
    Class<? extends MigrationExportOperation> operationClass, MigrationFileType fileType, OrchestrationMode mode) {
    UUID migrationId = UUID.randomUUID();
    assertTrue(AnnotatedElementUtils.hasAnnotation(operationClass, Service.class));
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(ExtractorService.class, () -> extractorServiceMock);
      context.registerBean(MigrationFileExecutionExportService.class, () -> fileExecutionServiceMock);
      context.registerBean(CsvService.class, () -> new CsvService(';', '"'));
      context.registerBean(ExtractionPollingProperties.class,
        () -> new ExtractionPollingProperties(Duration.ofSeconds(10), Duration.ofMinutes(30),
          new Timeouts(new Defaults(Duration.ofMinutes(30), Duration.ofHours(1)), null)));
      context.register(operationClass);
      context.refresh();

      MigrationExportOperation operation = context.getBean(operationClass);
      assertEquals(fileType, operation.getMigrationFileType());
      when(fileExecutionServiceMock.ensurePending(migrationId, fileType))
        .thenReturn(MigrationFileExecution.builder().status(MigrationFileExecutionStatus.EXPORTED).build());

      operation.execute(new MigrationRequestDto().migrationId(migrationId).orchestrationMode(mode));

      verify(fileExecutionServiceMock).ensurePending(migrationId, fileType);
    }
  }

  @ParameterizedTest
  @MethodSource("rejectOperations")
  void givenRejectBeanWhenCreatedThenUsesConfiguredFileType(
    Class<? extends MigrationExportRejectsOnlyOperation> operationClass, MigrationFileType fileType) {
    assertTrue(AnnotatedElementUtils.hasAnnotation(operationClass, Service.class));
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(ExtractorService.class, () -> extractorServiceMock);
      context.registerBean(MigrationFileExecutionExportService.class, () -> fileExecutionServiceMock);
      context.registerBean(MigrationExecutionRepository.class, () -> executionRepositoryMock);
      context.registerBean(MigrationDiscardDetailService.class, () -> discardDetailServiceMock);
      context.registerBean(MigrationDiscardFileService.class, () -> discardFileServiceMock);
      context.registerBean(FileService.class, () -> fileServiceMock);
      context.registerBean(CsvService.class, () -> new CsvService(';', '"'));
      context.registerBean(ExtractionPollingProperties.class,
        () -> new ExtractionPollingProperties(Duration.ofSeconds(10), Duration.ofMinutes(30),
          new Timeouts(new Defaults(Duration.ofMinutes(30), Duration.ofHours(1)), null)));
      context.register(operationClass);
      context.refresh();

      MigrationExportRejectsOnlyOperation operation = context.getBean(operationClass);
      assertEquals(fileType, operation.getMigrationFileType());
    }
  }

  private static Stream<Arguments> rejectOperations() {
    return Stream.of(
      Arguments.of(AssessmentsMigrationExportRejectionOnlyOperation.class, MigrationFileType.ASSESSMENTS),
      Arguments.of(AssessmentsRegistryMigrationExportRejectionOnlyOperation.class, MigrationFileType.ASSESSMENTS_REGISTRY),
      Arguments.of(DebtPositionsMigrationExportRejectionOnlyOperation.class, MigrationFileType.DEBT_POSITIONS),
      Arguments.of(DebtPositionsPaidMigrationExportRejectionOnlyOperation.class, MigrationFileType.DEBT_POSITIONS_PAID),
      Arguments.of(DebtPositionsTypeMigrationExportRejectionOnlyOperation.class, MigrationFileType.DEBT_POSITIONS_TYPE),
      Arguments.of(DebtPositionsTypeOrgMigrationExportRejectionOnlyOperation.class, MigrationFileType.DEBT_POSITIONS_TYPE_ORG),
      Arguments.of(DebtPositionsTypeOrgOperatorsMigrationExportRejectionOnlyOperation.class, MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS),
      Arguments.of(OrganizationsMigrationExportRejectionOnlyOperation.class, MigrationFileType.ORGANIZATIONS),
      Arguments.of(OrgSilServicesMigrationExportRejectionOnlyOperation.class, MigrationFileType.ORG_SIL_SERVICES),
      Arguments.of(PaymentNotificationMigrationExportRejectionOnlyOperation.class, MigrationFileType.PAYMENT_NOTIFICATION),
      Arguments.of(PaymentsReportingMyPayMigrationExportRejectionOnlyOperation.class, MigrationFileType.PAYMENTS_REPORTING_MYPAY),
      Arguments.of(PaymentsReportingMyPivotMigrationExportRejectionOnlyOperation.class, MigrationFileType.PAYMENTS_REPORTING_MYPIVOT),
      Arguments.of(TreasuryCsvCompleteMigrationExportRejectionOnlyOperation.class, MigrationFileType.TREASURY_CSV_COMPLETE)
    );
  }

  private static Stream<Arguments> operations() {
    return Stream.of(
      Arguments.of(AssessmentsMigrationExportOperation.class, MigrationFileType.ASSESSMENTS),
      Arguments.of(AssessmentsRegistryMigrationExportOperation.class, MigrationFileType.ASSESSMENTS_REGISTRY),
      Arguments.of(DebtPositionsMigrationExportOperation.class, MigrationFileType.DEBT_POSITIONS),
      Arguments.of(DebtPositionsPaidMigrationExportOperation.class, MigrationFileType.DEBT_POSITIONS_PAID),
      Arguments.of(DebtPositionsTypeMigrationExportOperation.class, MigrationFileType.DEBT_POSITIONS_TYPE),
      Arguments.of(DebtPositionsTypeOrgMigrationExportOperation.class, MigrationFileType.DEBT_POSITIONS_TYPE_ORG),
      Arguments.of(DebtPositionsTypeOrgOperatorsMigrationExportOperation.class, MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS),
      Arguments.of(OrganizationsMigrationExportOperation.class, MigrationFileType.ORGANIZATIONS),
      Arguments.of(OrgSilServicesMigrationExportOperation.class, MigrationFileType.ORG_SIL_SERVICES),
      Arguments.of(PaymentNotificationMigrationExportOperation.class, MigrationFileType.PAYMENT_NOTIFICATION),
      Arguments.of(PaymentsReportingMyPayMigrationExportOperation.class, MigrationFileType.PAYMENTS_REPORTING_MYPAY),
      Arguments.of(PaymentsReportingMyPivotMigrationExportOperation.class, MigrationFileType.PAYMENTS_REPORTING_MYPIVOT),
      Arguments.of(TreasuryCsvCompleteMigrationExportOperation.class, MigrationFileType.TREASURY_CSV_COMPLETE)
    ).flatMap(operation -> Stream.of(OrchestrationMode.FULL, OrchestrationMode.DELTA)
      .map(mode -> Arguments.of(operation.get()[0], operation.get()[1], mode)));
  }
}
