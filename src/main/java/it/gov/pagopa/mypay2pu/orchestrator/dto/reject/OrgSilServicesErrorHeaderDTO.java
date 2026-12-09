package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class OrgSilServicesErrorHeaderDTO extends ErrorFileHeaderDTO {
  @CsvBindByName(column = "Ipa Code")
  private String ipaCode;

  @CsvBindByName(column = "ApplicationName")
  private String applicationName;
}
