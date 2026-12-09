package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@SuperBuilder
@Getter
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DebtPositionsPaidTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Ipa Code")
  private String ipaCode;

  @CsvBindByName(column = "iuv")
  private String iuv;
}
