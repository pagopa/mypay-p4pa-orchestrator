package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DebtPositionsTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Ipa Code")
  private String ipaCode;

  @CsvBindByName(column = "iuv")
  private String iuv;
}
