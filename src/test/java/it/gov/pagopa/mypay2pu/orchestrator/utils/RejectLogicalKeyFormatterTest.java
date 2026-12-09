package it.gov.pagopa.mypay2pu.orchestrator.utils;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RejectLogicalKeyFormatterTest {

  @Test
  void givenPaddedDuplicatesWhenFormatThenPreservesFirstOccurrenceOrder() {
    var keys = new RejectLogicalKeyFormatter();
    keys.add(" A ");
    keys.add("B");
    keys.add("A");
    assertEquals("A,B", keys.format());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\u2003", "a,b", "a|b"})
  void givenInvalidValuesWhenAddThenRejectsThem(String value) {
    var keys = new RejectLogicalKeyFormatter();

    assertThrows(InvalidValueException.class, () -> keys.add(value));
  }

  @Test
  void givenNullValueWhenAddThenRejectsIt() {
    var keys = new RejectLogicalKeyFormatter();

    assertThrows(InvalidValueException.class, () -> keys.add(null));
  }

  @Test
  void givenEmptyAccumulatorWhenFormatThenRejectsIt() {
    var keys = new RejectLogicalKeyFormatter();

    assertThrows(InvalidValueException.class, keys::format);
  }

  @Test
  void givenMultipleDistinctKeysWhenFormatThenIncludesThemAll() {
    var keys = new RejectLogicalKeyFormatter();
    keys.add("A");
    keys.add("B");
    keys.add("C");

    assertEquals("A,B,C", keys.format());
  }

  @Test
  void givenLongKeyWhenAddThenDoesNotApplyAnUnconfiguredLengthLimit() {
    var keys = new RejectLogicalKeyFormatter();
    String longValue = "x".repeat(10_000);

    keys.add(longValue);

    assertEquals(longValue, keys.format());
  }

  @Test
  void givenRepeatedPairComponentsWhenFormatThenDeduplicatesWholePairsAndPreservesAlignment() {
    var keys = new RejectLogicalKeyFormatter();
    keys.addPair(" 2025 ", " A ");
    keys.addPair("2025", "B");
    keys.addPair("2026", "A");
    keys.addPair("2025", "A");

    assertEquals("2025,2025,2026|A,B,A", keys.format());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "2025,2026", "2025|2026"})
  void givenInvalidPairComponentWhenAddPairThenRejectsIt(String value) {
    var keys = new RejectLogicalKeyFormatter();

    assertThrows(InvalidValueException.class, () -> keys.addPair(value, "A"));
    assertThrows(InvalidValueException.class, () -> keys.addPair("2025", value));
  }

  @Test
  void givenMissingPairComponentWhenAddPairThenRejectsIt() {
    var keys = new RejectLogicalKeyFormatter();

    assertThrows(InvalidValueException.class, () -> keys.addPair(null, "A"));
    assertThrows(InvalidValueException.class, () -> keys.addPair("2025", null));
  }

  @Test
  void givenMixedKeyShapesWhenAddThenRejectsInsteadOfDroppingKeys() {
    var values = new RejectLogicalKeyFormatter();
    values.add("A");
    var pairs = new RejectLogicalKeyFormatter();
    pairs.addPair("2025", "A");

    assertThrows(InvalidValueException.class, () -> values.addPair("2025", "A"));
    assertThrows(InvalidValueException.class, () -> pairs.add("B"));
  }
}
