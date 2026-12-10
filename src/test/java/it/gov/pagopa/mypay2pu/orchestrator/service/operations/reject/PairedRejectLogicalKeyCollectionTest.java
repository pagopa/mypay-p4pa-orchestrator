package it.gov.pagopa.mypay2pu.orchestrator.service.operations.reject;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.service.rejectlogicalkey.PairedRejectLogicalKeyCollection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PairedRejectLogicalKeyCollectionTest {
  @Test
  void givenRepeatedPairComponentsWhenFormatThenDeduplicatesWholePairsAndPreservesAlignment() {
    var keys = new PairedRejectLogicalKeyCollection();
    assertFalse(keys.hasRows());
    keys.add(" 2025 ", " A ");
    keys.add("2025", "B");
    keys.add("2026", "A");
    keys.add("2025", "A");

    assertTrue(keys.hasRows());
    assertEquals("2025,2025,2026|A,B,A", keys.format());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\u2003", "2025,2026", "2025|2026"})
  void givenInvalidPairComponentWhenAddThenRejectsIt(String value) {
    var keys = new PairedRejectLogicalKeyCollection();

    assertThrows(InvalidValueException.class, () -> keys.add(value, "A"));
    assertThrows(InvalidValueException.class, () -> keys.add("2025", value));
    assertFalse(keys.hasRows());
  }

  @Test
  void givenEmptyCollectionWhenFormatThenRejectsIt() {
    var keys = new PairedRejectLogicalKeyCollection();

    assertThrows(InvalidValueException.class, keys::format);
  }
}
