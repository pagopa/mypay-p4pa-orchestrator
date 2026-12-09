package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.CsvService;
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
import it.gov.pagopa.mypay2pu.orchestrator.utils.RejectLogicalKeyFormatter;
import org.junit.jupiter.api.Test;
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
    RejectLogicalKeyFormatter keys = new RejectLogicalKeyFormatter();

    operation(type).readRejectKeys("IPA", file, keys);

    assertTrue(keys.hasRows());
    if (expected != null) {
      assertEquals(expected, keys.format());
    }
  }

  @ParameterizedTest
  @MethodSource("invalidRows")
  void givenInvalidRejectRowWhenReadRejectKeysThenFails(MigrationFileType type, String content,
                                                         String expectedCode) throws IOException {
    Path file = writeCsv(content);
    var operation = operation(type);
    var keys = new RejectLogicalKeyFormatter();

    var failure = assertThrows(InvalidValueException.class, () -> operation.readRejectKeys("IPA", file, keys));

    assertEquals(expectedCode, failure.getCode());
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileType.class, names = {"PAYMENTS_REPORTING_MYPAY", "PAYMENTS_REPORTING_MYPIVOT"})
  void givenUndefinedContractWhenReadRejectKeysThenFails(MigrationFileType type) {
    var operation = operation(type);
    var keys = new RejectLogicalKeyFormatter();
    Path path = temporaryDirectory.resolve("reject.csv");

    var failure = assertThrows(InvalidValueException.class,
      () -> operation.readRejectKeys("IPA", path, keys));

    assertEquals("REJECTS_ONLY_NOT_SUPPORTED", failure.getCode());
  }

  @Test
  void givenRejectModeWhenExecuteThenFailsBeforeStartingExport() {
    var operation = operation(MigrationFileType.ORGANIZATIONS);
    var request = new MigrationRequestDto().orchestrationMode(OrchestrationMode.REJECTS_ONLY);

    var failure = assertThrows(InvalidValueException.class, () -> operation.execute(request));

    assertEquals("REJECTS_ONLY_NOT_SUPPORTED", failure.getCode());
  }

  private Path writeCsv(String content) throws IOException {
    return Files.writeString(temporaryDirectory.resolve("reject.csv"), content);
  }

  private AbstractMigrationExportRejectOnlyOperation operation(MigrationFileType type) {
    return switch (type) {
      case DEBT_POSITIONS -> new DebtPositionsMigrationExportOperation(null, null, null, csv);
      case DEBT_POSITIONS_PAID -> new DebtPositionsPaidMigrationExportOperation(null, null, null, csv);
      case DEBT_POSITIONS_TYPE -> new DebtPositionsTypeMigrationExportOperation(null, null, null, csv);
      case DEBT_POSITIONS_TYPE_ORG -> new DebtPositionsTypeOrgMigrationExportOperation(null, null, null, csv);
      case DEBT_POSITIONS_TYPE_ORG_OPERATORS -> new DebtPositionsTypeOrgOperatorsMigrationExportOperation(null, null, null, csv);
      case ORGANIZATIONS -> new OrganizationsMigrationExportOperation(null, null, null, csv);
      case ORG_SIL_SERVICES -> new OrgSilServicesMigrationExportOperation(null, null, null, csv);
      case PAYMENT_NOTIFICATION -> new PaymentNotificationMigrationExportOperation(null, null, null, csv);
      case ASSESSMENTS -> new AssessmentsMigrationExportOperation(null, null, null, csv);
      case ASSESSMENTS_REGISTRY -> new AssessmentsRegistryMigrationExportOperation(null, null, null, csv);
      case TREASURY_CSV_COMPLETE -> new TreasuryCsvCompleteMigrationExportOperation(null, null, null, csv);
      case PAYMENTS_REPORTING_MYPAY -> new PaymentsReportingMyPayMigrationExportOperation(null, null, null);
      case PAYMENTS_REPORTING_MYPIVOT -> new PaymentsReportingMyPivotMigrationExportOperation(null, null, null);
    };
  }

  private static Stream<Arguments> mappings() {
    return Stream.of(
      Arguments.of(MigrationFileType.DEBT_POSITIONS, "Ipa Code;iuv\nIPA;IUV1\n", "IUV1"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_PAID, "Ipa Code;iuv\nIPA; IUV1 \nIPA;IUV2\nIPA;IUV1\n", "IUV1,IUV2"),
      Arguments.of(MigrationFileType.ASSESSMENTS, "Assessment code;Organization IPA code\n CODE1 ;IPA\nCODE2;IPA\n", "CODE1,CODE2"),
      Arguments.of(MigrationFileType.ASSESSMENTS_REGISTRY, "Assessment code;Organization IPA code\nCODE1;IPA\n", "CODE1"),
      Arguments.of(MigrationFileType.TREASURY_CSV_COMPLETE, "Anno Bolletta;Codice Bolletta\n2025;A\n2025;B\n2026;A\n", "2025,2025,2026|A,B,A"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE, "Debt Position Type Code;Broker CF\nTYPE;CF\n", "TYPE"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG, "Debt Position Type Code;Organization Id\nTYPE;1\n", "TYPE"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS, "Debt Position Type Code;Organization Id\nTYPE;1\n", "TYPE"),
      Arguments.of(MigrationFileType.ORGANIZATIONS, "Ipa Code\nIPA\n", null),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\nIPA;app\n", null),
      Arguments.of(MigrationFileType.PAYMENT_NOTIFICATION, "IUV;IUD\nIUV1;IUD1\n", "IUD1")
    );
  }

  private static Stream<Arguments> invalidRows() {
    return Stream.of(
      Arguments.of(MigrationFileType.DEBT_POSITIONS, "Ipa Code;iuv\nOTHER;IUV1\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_PAID, "Ipa Code;iuv\nIPA;IUV1\nOTHER;IUV2\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.ORGANIZATIONS, "Ipa Code\nIPA\nOTHER\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.ORG_SIL_SERVICES, "Ipa Code;ApplicationName\nIPA;app\nOTHER;app\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.ASSESSMENTS, "Assessment code;Organization IPA code\nCODE1;OTHER\n", "INVALID_REJECT_IPA"),
      Arguments.of(MigrationFileType.ASSESSMENTS_REGISTRY, "Assessment code;Organization IPA code\n;IPA\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE, "Debt Position Type Code;Broker CF\n;CF\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG, "Debt Position Type Code;Organization Id\n;1\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS, "Debt Position Type Code;Organization Id\n;1\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.PAYMENT_NOTIFICATION, "IUV;IUD\nIUV1;\n", "INVALID_REJECT_LOGICAL_KEY"),
      Arguments.of(MigrationFileType.TREASURY_CSV_COMPLETE, "Anno Bolletta;Codice Bolletta\n2025;A|B\n", "INVALID_REJECT_LOGICAL_KEY")
    );
  }
}
