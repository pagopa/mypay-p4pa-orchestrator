package it.gov.pagopa.mypay2pu.orchestrator.dto.reject;

import com.opencsv.bean.CsvBindByName;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@EqualsAndHashCode
public abstract class ErrorFileHeaderDTO {
  @CsvBindByName(column = "File Name")
  private String fileName;

  @CsvBindByName(column = "Row Number")
  private Long rowNumber;

  @CsvBindByName(column = "Error Code")
  private String errorCode;

  @CsvBindByName(column = "Error Message")
  private String errorMessage;
}
