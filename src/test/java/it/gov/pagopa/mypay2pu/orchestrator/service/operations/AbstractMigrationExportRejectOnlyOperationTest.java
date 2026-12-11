package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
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
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class AbstractMigrationExportRejectOnlyOperationTest {
  @TempDir
  Path temporaryDirectory;
  private final CsvService csv = new CsvService(';', '"');

  @ParameterizedTest
  @MethodSource("mappings")
  void givenRejectCsvWhenReadRejectKeysThenCollectsExpectedKeys(MigrationFileType type, String content,
                                                                String expected) throws IOException {
    Path file = writeCsv(content);
    RejectLogicalKeyCollection keys = operation(type).readRejectKeys("IPA", file);

    assertTrue(keys.hasRows());
    assertEquals(expected, keys.format());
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

  @ParameterizedTest
  @EnumSource(OrchestrationMode.class)
  void givenAnyModeWhenExecuteThenFailsBeforeStartingExport(OrchestrationMode mode) {
    var operation = operation(MigrationFileType.ORGANIZATIONS);
    var request = new MigrationRequestDto().orchestrationMode(mode);

    var failure = assertThrows(InvalidValueException.class, () -> operation.execute(request));

    assertEquals("REJECTS_ONLY_NOT_SUPPORTED", failure.getCode());
  }

  private Path writeCsv(String content) throws IOException {
    return Files.writeString(temporaryDirectory.resolve("reject.csv"), content);
  }

  private AbstractMigrationExportRejectOnlyOperation operation(MigrationFileType type) {
    return switch (type) {
      case DEBT_POSITIONS -> new DebtPositionsMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case DEBT_POSITIONS_PAID -> new DebtPositionsPaidMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case DEBT_POSITIONS_TYPE -> new DebtPositionsTypeMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case DEBT_POSITIONS_TYPE_ORG -> new DebtPositionsTypeOrgMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case DEBT_POSITIONS_TYPE_ORG_OPERATORS -> new DebtPositionsTypeOrgOperatorsMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case ORGANIZATIONS -> new OrganizationsMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case ORG_SIL_SERVICES -> new OrgSilServicesMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case PAYMENT_NOTIFICATION -> new PaymentNotificationMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case ASSESSMENTS -> new AssessmentsMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case ASSESSMENTS_REGISTRY -> new AssessmentsRegistryMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case TREASURY_CSV_COMPLETE -> new TreasuryCsvCompleteMigrationExportRejectionOnlyOperation(null, null, null, csv);
      case PAYMENTS_REPORTING_MYPAY -> new PaymentsReportingMyPayMigrationExportRejectionOnlyOperation(null, null, null);
      case PAYMENTS_REPORTING_MYPIVOT -> new PaymentsReportingMyPivotMigrationExportRejectionOnlyOperation(null, null, null);
    };
  }

  private static Stream<Arguments> mappings() {
    return Stream.of(
      Arguments.of(MigrationFileType.DEBT_POSITIONS, "Ipa Code;iuv\nIPA;IUV1\n", "IUV1"),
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
      Arguments.of(MigrationFileType.DEBT_POSITIONS, "Ipa Code;iuv\nOTHER;IUV1\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_PAID, "Ipa Code;iuv\nIPA;IUV1\nOTHER;IUV2\n", "INVALID_REJECT_IPA"),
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
