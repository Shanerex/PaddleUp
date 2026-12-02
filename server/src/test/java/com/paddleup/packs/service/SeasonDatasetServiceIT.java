package com.paddleup.packs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.SeasonPlayerDto;
import com.paddleup.packs.exception.NoValidRowsException;
import com.paddleup.packs.util.DatasetFileReader.Format;
import com.paddleup.support.AbstractPostgresIT;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** AC-3, AC-4, AC-5: partial import into immutable versions. */
class SeasonDatasetServiceIT extends AbstractPostgresIT {

  private static final String PACK = "cricket-t20";
  private static final String HEADER = "name,country,role,tags,base_price,set,provider_id\n";

  @Autowired SeasonDatasetService datasets;
  @Autowired JdbcTemplate jdbc;

  private UserId admin() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users (id, email, display_name, avatar, created_at, updated_at)"
            + " VALUES (?, ?, 'Ann', 'preset-01', now(), now())",
        id,
        "ds-" + id + "@example.test");
    return new UserId(id);
  }

  private int latestVersion() {
    return datasets.latestSummary(PACK).map(d -> d.version()).orElse(0);
  }

  private static byte[] csv(String rows) {
    return (HEADER + rows).getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void aMixedFileStoresOnlyTheValidRowsAsTheNextVersionAndNamesEachRejectedField() {
    int before = latestVersion();
    byte[] file =
        csv(
            """
            Ann Lee,Chile,BAT,capped;overseas,20,Marquee,p-1
            Bad Role,Peru,SPIN,capped,20,Marquee,
            Bad Tag,Peru,BOWL,mystery,20,Marquee,
            Bad Price,Peru,AR,,-5,Marquee,
            Cy Day,Chile,WK,uncapped,100,Capped Batters,
            """);

    var report = datasets.importFile(admin(), PACK, Format.CSV, file);

    assertThat(report.version()).isEqualTo(before + 1);
    assertThat(report.totalRows()).isEqualTo(5);
    assertThat(report.imported()).isEqualTo(2);
    assertThat(report.skipped()).isEqualTo(3);
    assertThat(report.rows())
        .extracting(r -> r.row() + ":" + r.field())
        .containsExactly("2:role", "3:tags", "4:base_price");
    assertThat(report.moreProblems()).isZero();
    var stored = datasets.latest(PACK).orElseThrow();
    assertThat(stored.version()).isEqualTo(before + 1);
    assertThat(stored.rejectedCount()).isEqualTo(3);
    assertThat(stored.players())
        .extracting(SeasonPlayerDto::name)
        .containsExactly("Ann Lee", "Cy Day");
    assertThat(stored.players()).extracting(SeasonPlayerDto::position).containsExactly(0, 1);
    assertThat(stored.players().get(0).tags()).containsExactly("capped", "overseas");
    assertThat(stored.players().get(0).providerId()).isEqualTo("p-1");
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM season_players WHERE dataset_id = ? AND name LIKE 'Bad%'",
                Integer.class, stored.id()))
        .isZero();
  }

  @Test
  void aFileWithNoValidRowsThrowsWithTheReportAndLeavesTheLatestVersionAlone() {
    datasets.importFile(admin(), PACK, Format.CSV, csv("Ann,Chile,BAT,,20,Marquee,\n"));
    var latest = datasets.latest(PACK).orElseThrow();

    assertThatThrownBy(
            () ->
                datasets.importFile(
                    admin(),
                    PACK,
                    Format.CSV,
                    csv("A,Chile,NOPE,,20,S,\nB,Chile,BAT,nope,20,S,\nC,Chile,BAT,,7,S,\n")))
        .isInstanceOfSatisfying(
            NoValidRowsException.class,
            e -> {
              assertThat(e.report().version()).isNull();
              assertThat(e.report().imported()).isZero();
              assertThat(e.report().skipped()).isEqualTo(3);
              assertThat(e.report().rows()).hasSize(3);
            });

    assertThat(datasets.latest(PACK).orElseThrow().id()).isEqualTo(latest.id());
    assertThat(latestVersion()).isEqualTo(latest.version());
  }

  @Test
  void aSecondImportMakesTheNextVersionAndTheFirstKeepsItsContents() {
    var first = datasets.importFile(admin(), PACK, Format.CSV, csv("One,Chile,BAT,,20,A,\n"));
    var firstStored = datasets.latest(PACK).orElseThrow();

    var second =
        datasets.importFile(
            admin(), PACK, Format.CSV, csv("Two,Chile,BAT,,20,B,\nThree,Chile,BOWL,,20,B,\n"));

    assertThat(second.version()).isEqualTo(first.version() + 1);
    assertThat(datasets.list(PACK).get(0).version()).isEqualTo(second.version());
    var again = datasets.player(firstStored.id(), firstStored.players().get(0).id()).orElseThrow();
    assertThat(again.name()).isEqualTo("One");
    assertThat(datasets.latest(PACK).orElseThrow().playerCount()).isEqualTo(2);
  }

  @Test
  void theSetOrderFollowsFirstAppearanceInTheFile() {
    datasets.importFile(
        admin(),
        PACK,
        Format.CSV,
        csv(
            """
            a,Chile,BAT,,20,Zeta,
            b,Chile,BAT,,20,Alpha,
            c,Chile,BAT,,20,Zeta,
            d,Chile,BAT,,20,Mid,
            """));

    var stored = datasets.latest(PACK).orElseThrow();

    assertThat(stored.setOrder()).containsExactly("Zeta", "Alpha", "Mid");
  }

  @Test
  void aSetOnlyRejectedRowsUseIsNotInTheOrder() {
    datasets.importFile(
        admin(), PACK, Format.CSV, csv("a,Chile,BAT,,20,Kept,\nb,Chile,NOPE,,20,Ghost,\n"));

    assertThat(datasets.latest(PACK).orElseThrow().setOrder()).containsExactly("Kept");
  }

  @Test
  void theReportListsAtMostOneHundredProblemsAndCountsTheRest() {
    var rows = new StringBuilder("Good,Chile,BAT,,20,S,\n");
    for (int i = 0; i < 130; i++) {
      rows.append("Bad").append(i).append(",Chile,NOPE,,20,S,\n");
    }

    var report = datasets.importFile(admin(), PACK, Format.CSV, csv(rows.toString()));

    assertThat(report.rows()).hasSize(100);
    assertThat(report.moreProblems()).isEqualTo(30);
    assertThat(report.skipped()).isEqualTo(130);
  }

  @Test
  void theProviderIndexMapsProviderIdsToSeasonPlayersInOneQueryAndSkipsPlayersWithoutOne() {
    var report =
        datasets.importFile(
            admin(),
            PACK,
            Format.CSV,
            csv(
                """
                Ann Lee,Chile,BAT,capped,20,Marquee,pidx-1
                Bo Ray,Peru,BOWL,,50,Marquee,
                Cy Day,Chile,AR,uncapped,100,Marquee,pidx-3
                """));
    var dataset = datasets.latest(PACK).orElseThrow();

    var index = datasets.providerIndex(dataset.id());

    assertThat(index).containsOnlyKeys("pidx-1", "pidx-3");
    assertThat(index.get("pidx-1"))
        .isEqualTo(
            dataset.players().stream()
                .filter(p -> "Ann Lee".equals(p.name()))
                .findFirst()
                .orElseThrow()
                .id());
    assertThat(datasets.packId(dataset.id())).contains(PACK);
    assertThat(datasets.packId(UUID.randomUUID())).isEmpty();
    assertThat(report.version()).isEqualTo(dataset.version());
    assertThat(datasets.providerIndex(UUID.randomUUID())).isEmpty();
  }

  @Test
  void anImportKeepsCareerStatsPerFormatAndSkipsARowNamingAnUndeclaredFormatOrField() {
    String header =
        "name,country,role,tags,base_price,set,career.ipl.matches,career.ipl.batting.runs,"
            + "career.ipl.bowling.wkts,career.odi.batting.runs,career.ipl.batting.balls\n";
    byte[] file =
        (header
                + "Ann Lee,Chile,BAT,capped,20,Marquee,41,\"1,412\",,,\n"
                + "No Stats,Peru,BOWL,capped,20,Marquee,,,,,\n"
                + "Odi Guy,Peru,AR,capped,20,Marquee,,,,55,\n"
                + "Ball Guy,Peru,AR,capped,20,Marquee,,,,,12\n")
            .getBytes(StandardCharsets.UTF_8);

    var report = datasets.importFile(admin(), PACK, Format.CSV, file);

    assertThat(report.imported()).isEqualTo(2);
    assertThat(report.skipped()).isEqualTo(2);
    assertThat(report.rows())
        .extracting(r -> r.row() + ":" + r.field() + ":" + r.message().substring(0, 10))
        .containsExactly(
            "3:career.odi.batting.runs:Not a Cric", "4:career.ipl.batting.balls:Not a Cric");
    var players = datasets.latest(PACK).orElseThrow().players();
    assertThat(players).extracting(SeasonPlayerDto::name).containsExactly("Ann Lee", "No Stats");
    var career = players.get(0).career().get("ipl");
    assertThat(career.played()).isEqualTo(41);
    assertThat(career.groups()).containsOnlyKeys("batting");
    assertThat(career.groups().get("batting")).containsEntry("runs", "1,412");
    assertThat(players.get(1).career()).isEmpty();
  }

  @Test
  void aJsonImportKeepsCareerStatsToo() {
    byte[] file =
        """
        {"players":[{"name":"Jay Kay","country":"Chile","role":"BOWL","tags":["capped"],"base_price":20,
          "set":"Marquee","career":{"t20i":{"matches":9,"bowling":{"wkts":"12","best":"3/22"}}}}]}
        """
            .getBytes(StandardCharsets.UTF_8);

    datasets.importFile(admin(), PACK, Format.JSON, file);

    var career = datasets.latest(PACK).orElseThrow().players().get(0).career().get("t20i");
    assertThat(career.played()).isEqualTo(9);
    assertThat(career.groups().get("bowling"))
        .containsEntry("wkts", "12")
        .containsEntry("best", "3/22");
  }
}
