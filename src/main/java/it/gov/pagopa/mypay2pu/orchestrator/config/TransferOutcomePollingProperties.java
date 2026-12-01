package it.gov.pagopa.mypay2pu.orchestrator.config;

import it.gov.pagopa.mypay2pu.orchestrator.utils.Utilities;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "orchestrator.transfer-outcome", ignoreUnknownFields = false)
public record TransferOutcomePollingProperties(Duration statusPollInterval, Duration statusTimeout) {

  public TransferOutcomePollingProperties {
    Utilities.validateDurationGreaterThanOneSecond("status-poll-interval", statusPollInterval);
    Utilities.validateDurationGreaterThanOneSecond("status-timeout", statusTimeout);
    Utilities.validateDurationGreaterThan("status-timeout", statusTimeout, statusPollInterval);
  }
}
