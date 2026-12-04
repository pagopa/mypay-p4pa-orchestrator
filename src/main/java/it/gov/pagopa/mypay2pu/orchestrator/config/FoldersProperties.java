package it.gov.pagopa.mypay2pu.orchestrator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "folders", ignoreUnknownFields = false)
public record FoldersProperties(String tmp) {

  public FoldersProperties {
    if (tmp == null || tmp.isBlank()) {
      throw new IllegalArgumentException("folders.tmp must not be blank");
    }
  }
}
