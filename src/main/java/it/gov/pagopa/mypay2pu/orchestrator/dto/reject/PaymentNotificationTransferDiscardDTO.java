package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class PaymentNotificationTransferDiscardDTO extends TransferDiscardDTO {
  @CsvBindByName(column = "IUV")
  private String iuv;

  @CsvBindByName(column = "IUD")
  private String iud;
}
