package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DebtPositionsTypeTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Debt Position Type Code")
  private String debtPositionTypeCode;

  @CsvBindByName(column = "Broker CF")
  private String brokerCf;
}
