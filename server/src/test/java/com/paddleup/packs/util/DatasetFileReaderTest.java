package com.paddleup.packs.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.packs.dto.PlayerInput;
import com.paddleup.packs.exception.DatasetFileException;
import com.paddleup.packs.exception.DatasetFileException.Reason;
import com.paddleup.packs.util.DatasetFileReader.Format;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** AC-1: a CSV and its equivalent JSON read to the same rows. */
class DatasetFileReaderTest {

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  private static final String CSV =
      """
      name,country,role,tags,base_price,set,provider_id
      Ann Lee,Chile,BAT,capped;overseas,20,Marquee,p-1
      "Bo, Jr",Peru,BOWL,,50,Marquee,
      Cy Day,Chile,AR,uncapped,100,Capped Batters,
      """;

  private static final String JSON =
      """
      {"players":[
        {"name":"Ann Lee","country":"Chile","role":"BAT","tags":["capped","overseas"],
         "base_price":20,"set":"Marquee","provider_id":"p-1"},
        {"name":"Bo, Jr","country":"Peru","role":"BOWL","tags":[],"base_price":"50","set":"Marquee"},
        {"name":"Cy Day","country":"Chile","role":"AR","tags":["uncapped"],"base_price":100,
         "set":"Capped Batters","provider_id":""}
      ]}
      """;

  @Test
  void aCsvAndItsEquivalentJsonGiveEqualRowsWithRowNumbers() {
    var fromCsv = DatasetFileReader.read(Format.CSV, bytes(CSV));
    var fromJson = DatasetFileReader.read(Format.JSON, bytes(JSON));

    assertThat(fromCsv).isEqualTo(fromJson);
    assertThat(fromCsv).extracting(DatasetFileReader.RawRow::rowNumber).containsExactly(1, 2, 3);
    assertThat(fromCsv.get(0).input().tags()).containsExactly("capped", "overseas");
    assertThat(fromCsv.get(0).input().providerId()).isEqualTo("p-1");
    assertThat(fromCsv.get(1).input().name()).isEqualTo("Bo, Jr");
    assertThat(fromCsv.get(1).input().providerId()).isNull();
  }

  @Test
  void aBomAndExtraColumnsAndBlankLinesAreTolerated() {
    String csv = "﻿name,country,role,tags,base_price,set,extra\n\nAnn,Chile,BAT,,20,Marquee,zzz\n";

    var rows = DatasetFileReader.read(Format.CSV, bytes(csv));

    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).input().providerId()).isNull();
  }

  @Test
  void aFileOverOneMegabyteIsRefused() {
    byte[] big = new byte[DatasetFileReader.MAX_BYTES + 1];

    assertThatThrownBy(() -> DatasetFileReader.read(Format.CSV, big))
        .isInstanceOfSatisfying(
            DatasetFileException.class, e -> assertThat(e.reason()).isEqualTo(Reason.TOO_LARGE));
  }

  @Test
  void moreThanTwoThousandRowsIsRefusedForBothFormats() {
    String rows =
        IntStream.rangeClosed(1, 2001)
            .mapToObj(i -> "P" + i + ",C,BAT,,20,S")
            .collect(Collectors.joining("\n"));
    String csv = "name,country,role,tags,base_price,set\n" + rows + "\n";
    String json =
        "{\"players\":["
            + IntStream.rangeClosed(1, 2001)
                .mapToObj(i -> "{\"name\":\"P" + i + "\"}")
                .collect(Collectors.joining(","))
            + "]}";

    for (var call :
        java.util.List.<Runnable>of(
            () -> DatasetFileReader.read(Format.CSV, bytes(csv)),
            () -> DatasetFileReader.read(Format.JSON, bytes(json)))) {
      assertThatThrownBy(call::run)
          .isInstanceOfSatisfying(
              DatasetFileException.class,
              e -> assertThat(e.reason()).isEqualTo(Reason.TOO_MANY_ROWS));
    }
  }

  @Test
  void twoThousandRowsIsAccepted() {
    String rows =
        IntStream.rangeClosed(1, 2000)
            .mapToObj(i -> "P" + i + ",C,BAT,,20,S")
            .collect(Collectors.joining("\n"));

    var read =
        DatasetFileReader.read(Format.CSV, bytes("name,country,role,tags,base_price,set\n" + rows));

    assertThat(read).hasSize(2000);
  }

  @Test
  void malformedFilesGiveATypedError() {
    String[][] bad = {
      {"csv", "name,country\nAnn,Chile\n"},
      {"csv", "name,country,role,tags,base_price,set\n\"unterminated,Chile,BAT,,20,S\n"},
      {"json", "{\"players\": [ {"},
      {"json", "[]"},
      {"json", "{\"people\":[]}"},
      {"json", "{\"players\":{}}"},
      {"json", "{\"players\":[[[[[[[[[[[[[[[1]]]]]]]]]]]]]]]}"}
    };
    for (String[] file : bad) {
      Format format = file[0].equals("csv") ? Format.CSV : Format.JSON;
      assertThatThrownBy(() -> DatasetFileReader.read(format, bytes(file[1])))
          .as(file[1])
          .isInstanceOfSatisfying(
              DatasetFileException.class, e -> assertThat(e.reason()).isEqualTo(Reason.MALFORMED));
    }
  }

  @Test
  void anEmptyFileOrAHeaderOnlyFileOrBadUtf8IsRefused() {
    assertThatThrownBy(() -> DatasetFileReader.read(Format.CSV, new byte[0]))
        .isInstanceOfSatisfying(
            DatasetFileException.class, e -> assertThat(e.reason()).isEqualTo(Reason.EMPTY));
    assertThatThrownBy(
            () ->
                DatasetFileReader.read(
                    Format.CSV, bytes("name,country,role,tags,base_price,set\n")))
        .isInstanceOfSatisfying(
            DatasetFileException.class, e -> assertThat(e.reason()).isEqualTo(Reason.EMPTY));
    assertThatThrownBy(() -> DatasetFileReader.read(Format.JSON, bytes("{\"players\":[]}")))
        .isInstanceOfSatisfying(
            DatasetFileException.class, e -> assertThat(e.reason()).isEqualTo(Reason.EMPTY));
    assertThatThrownBy(
            () -> DatasetFileReader.read(Format.CSV, new byte[] {(byte) 0xC3, (byte) 0x28}))
        .isInstanceOfSatisfying(
            DatasetFileException.class, e -> assertThat(e.reason()).isEqualTo(Reason.MALFORMED));
  }

  @Test
  void theFormatComesFromTheFileNameOrContentType() {
    assertThat(Format.detect("Players.CSV", null)).isEqualTo(Format.CSV);
    assertThat(Format.detect("p.json", "text/plain")).isEqualTo(Format.JSON);
    assertThat(Format.detect("p", "text/csv; charset=utf-8")).isEqualTo(Format.CSV);
    assertThat(Format.detect("p.txt", "text/plain")).isNull();
  }

  @Test
  void careerColumnsAndTheCareerObjectGiveTheSameFlatMapSkippingBlanks() {
    var csv =
        """
        name,country,role,tags,base_price,set,career.ipl.matches,career.ipl.batting.runs,career.ipl.bowling.wkts,career.t20.batting.sr
        Ann Lee,Chile,BAT,,20,Marquee,41,"1,412",,
        Bo Ray,Peru,BOWL,,20,Marquee,,,,
        """;
    var json =
        """
        {"players":[
          {"name":"Ann Lee","country":"Chile","role":"BAT","tags":[],"base_price":20,"set":"Marquee",
           "career":{"ipl":{"matches":41,"batting":{"runs":"1,412"},"bowling":{"wkts":null}}}},
          {"name":"Bo Ray","country":"Peru","role":"BOWL","tags":[],"base_price":20,"set":"Marquee"}
        ]}
        """;

    var fromCsv = DatasetFileReader.read(Format.CSV, bytes(csv));
    var fromJson = DatasetFileReader.read(Format.JSON, bytes(json));

    assertThat(fromCsv.get(0).input().career())
        .containsExactly(
            java.util.Map.entry("ipl.matches", "41"),
            java.util.Map.entry("ipl.batting.runs", "1,412"));
    assertThat(fromCsv.get(1).input().career()).isEmpty();
    assertThat(fromJson).isEqualTo(fromCsv);
  }

  @Test
  void aFileWithoutCareerColumnsReadsWithNoCareer() {
    assertThat(DatasetFileReader.read(Format.CSV, bytes(CSV)))
        .allSatisfy(r -> assertThat(r.input().career()).isEmpty());
  }

  @Test
  void aJsonCareerLeafThatIsNeitherTextNorANumberKeepsItsPathWithNoValue() {
    var json =
        "{\"players\":[{\"name\":\"A\",\"country\":\"C\",\"role\":\"r\",\"base_price\":1,\"set\":\"s\","
            + "\"career\":{\"ipl\":{\"matches\":41.0,\"batting\":{\"hs\":true}}}}]}";

    var career = DatasetFileReader.read(Format.JSON, bytes(json)).get(0).input().career();

    assertThat(career).containsEntry("ipl.matches", "41.0").containsEntry("ipl.batting.hs", null);
  }

  @ParameterizedTest
  @ValueSource(strings = {"[\"ipl\"]", "\"ipl\"", "41"})
  void aJsonCareerThatIsNotAnObjectIsKeptWholeSoTheRulesCanRejectIt(String career) {
    var json =
        "{\"players\":[{\"name\":\"A\",\"country\":\"C\",\"role\":\"r\",\"base_price\":1,\"set\":\"s\","
            + "\"career\":"
            + career
            + "}]}";

    assertThat(DatasetFileReader.read(Format.JSON, bytes(json)).get(0).input().career())
        .containsExactly(java.util.Map.entry(PlayerInput.CAREER_NOT_OBJECT, career));
  }

  @Test
  void aCareerHeaderInAnyCaseIsReadSoItIsJudgedNotDropped() {
    var csv =
        """
        name,country,role,tags,base_price,set,Career.ipl.batting.runs,CAREER.IPL.matches
        Ann Lee,Chile,BAT,,20,Marquee,900,41
        """;

    assertThat(DatasetFileReader.read(Format.CSV, bytes(csv)).get(0).input().career())
        .containsOnlyKeys("ipl.batting.runs", "IPL.matches");
  }

  @Test
  void aJsonCareerValueThatIsAListKeepsItsPathSoTheRulesCanRejectIt() {
    var json =
        "{\"players\":[{\"name\":\"A\",\"country\":\"C\",\"role\":\"r\",\"base_price\":1,\"set\":\"s\","
            + "\"career\":{\"ipl\":{\"batting\":{\"runs\":[1,2]}}}}]}";

    assertThat(DatasetFileReader.read(Format.JSON, bytes(json)).get(0).input().career())
        .containsOnlyKeys("ipl.batting.runs");
  }
}
