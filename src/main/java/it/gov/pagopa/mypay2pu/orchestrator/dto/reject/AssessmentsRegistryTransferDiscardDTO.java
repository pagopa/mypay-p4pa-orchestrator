package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class AssessmentsRegistryTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Assessment code")
  private String assessmentCode;

  @CsvBindByName(column = "Organization IPA code")
  private String organizationIpaCode;
}
