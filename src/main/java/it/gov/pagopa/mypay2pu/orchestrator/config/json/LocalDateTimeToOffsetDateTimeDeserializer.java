package it.gov.pagopa.mypay2pu.orchestrator.config.json;

import it.gov.pagopa.mypay2pu.orchestrator.utils.Constants;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

@Configuration
public class LocalDateTimeToOffsetDateTimeDeserializer extends ValueDeserializer<OffsetDateTime> {

  @Override
  public OffsetDateTime deserialize(JsonParser p, DeserializationContext ctxt) {
    String dateString = p.getValueAsString();
    return parseString(dateString);
  }

  public static OffsetDateTime parseString(String dateString) {
    if (dateString.contains("+") || dateString.endsWith("Z")) {
      return OffsetDateTime.parse(dateString);
    } else {
      return ZonedDateTime.of(LocalDateTime.parse(dateString), Constants.ZONEID).toOffsetDateTime();
    }
  }
}
