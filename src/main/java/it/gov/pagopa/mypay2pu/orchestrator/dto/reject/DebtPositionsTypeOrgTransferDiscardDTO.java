package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DebtPositionsTypeOrgTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Debt Position Type Code")
  private String debtPositionTypeCode;

  @CsvBindByName(column = "Organization Id")
  private Long organizationId;
}
