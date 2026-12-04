package it.gov.pagopa.mypay2pu.orchestrator.dto;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import java.util.UUID;
import org.springframework.core.io.Resource;

public record DiscardFile(
  UUID sourceDetailId,
  String ipaCode,
  MigrationFileType fileType,
  String fileName,
  Resource content
) {
}
