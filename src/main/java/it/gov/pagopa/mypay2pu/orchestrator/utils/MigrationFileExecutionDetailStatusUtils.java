package it.gov.pagopa.mypay2pu.orchestrator.utils;

import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import java.util.EnumSet;
import java.util.Set;

public final class MigrationFileExecutionDetailStatusUtils {

  private static final Set<MigrationFileExecutionDetailStatus> TERMINAL_STATUSES = EnumSet.of(
    MigrationFileExecutionDetailStatus.COMPLETED,
    MigrationFileExecutionDetailStatus.PARTIAL,
    MigrationFileExecutionDetailStatus.FAILED
  );

  private MigrationFileExecutionDetailStatusUtils() {
  }

  public static boolean isTerminal(MigrationFileExecutionDetailStatus status) {
    return TERMINAL_STATUSES.contains(status);
  }
}
