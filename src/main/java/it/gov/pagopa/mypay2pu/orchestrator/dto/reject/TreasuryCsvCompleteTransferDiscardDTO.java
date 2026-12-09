package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class TreasuryCsvCompleteTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "Anno Bolletta")
  private String billYear;

  @CsvBindByName(column = "Codice Bolletta")
  private String billCode;
}
