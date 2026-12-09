package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DebtPositionsTypeOrgOperatorsTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Debt Position Type Code")
  private String debtPositionTypeCode;

  @CsvBindByName(column = "Organization Id")
  private Long organizationId;
}
