package com.paddleup.packs.service;

import static com.paddleup.packs.PackTestSupport.STUB_DIR;
import static com.paddleup.packs.PackTestSupport.loadFailure;
import static com.paddleup.packs.PackTestSupport.runner;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.packs.dto.CareerFieldDto;
import com.paddleup.packs.dto.CareerFormatDto;
import com.paddleup.packs.dto.CareerGroupDto;
import com.paddleup.packs.dto.CareerPlayedDto;
import com.paddleup.packs.dto.CareerStatsBlockDto;
import com.paddleup.packs.exception.PackLoadException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** AC-1: the pack's optional career-stats block, validated on load. */
class CareerStatsBlockTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @TempDir Path dir;

  private static final String GOOD =
      """
      {"formats":[{"id":"a","label":"Alpha"},{"id":"b","label":"Beta"}],
       "groups":[{"id":"g1","label":"First","fields":[{"id":"x","label":"X"},{"id":"y","label":"Y"}]},
                 {"id":"g2","label":"Second","fields":[{"id":"x","label":"X"}]}],
       "emptyState":"Nothing on file",
       "heading":"Record in {format}",
       "played":{"id":"games","one":"{n} game","other":"{n} games"}}""";

  private ObjectNode stubWith(String block) throws Exception {
    var root = (ObjectNode) mapper.readTree(STUB_DIR.resolve("stub-football.json").toFile());
    if (block != null) {
      root.set("careerStats", mapper.readTree(block));
    }
    return root;
  }

  private void write(ObjectNode root) throws Exception {
    Files.writeString(dir.resolve("pack.json"), mapper.writeValueAsString(root));
  }

  private PackLoadException failWith(Consumer<ObjectNode> defect) throws Exception {
    var root = stubWith(GOOD);
    defect.accept((ObjectNode) root.get("careerStats"));
    write(root);
    return loadFailure(dir);
  }

  @Test
  void aValidBlockIsReadInDeclaredOrder() throws Exception {
    write(stubWith(GOOD));
    runner(dir)
        .run(
            ctx -> {
              assertThat(ctx).hasNotFailed();
              var block = ctx.getBean(PackService.class).get("stub-football").careerStats();
              assertThat(block)
                  .isEqualTo(
                      new CareerStatsBlockDto(
                          List.of(
                              new CareerFormatDto("a", "Alpha"), new CareerFormatDto("b", "Beta")),
                          List.of(
                              new CareerGroupDto(
                                  "g1",
                                  "First",
                                  List.of(
                                      new CareerFieldDto("x", "X"), new CareerFieldDto("y", "Y"))),
                              new CareerGroupDto(
                                  "g2", "Second", List.of(new CareerFieldDto("x", "X")))),
                          "Nothing on file",
                          "Record in {format}",
                          new CareerPlayedDto("games", "{n} game", "{n} games")));
            });
  }

  @Test
  void aPackWithoutTheBlockLoadsWithNone() {
    runner(STUB_DIR)
        .run(
            ctx -> {
              assertThat(ctx).hasNotFailed();
              assertThat(ctx.getBean(PackService.class).get("stub-football").careerStats())
                  .isNull();
            });
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "formats missing, careerStats.formats",
    "formats empty, careerStats.formats",
    "groups missing, careerStats.groups",
    "groups empty, careerStats.groups",
    "emptyState missing, careerStats.emptyState",
    "emptyState blank, careerStats.emptyState",
    "emptyState markup, careerStats.emptyState",
    "format id bad, careerStats.formats[0].id",
    "format label blank, careerStats.formats[1].label",
    "format id duplicate, careerStats.formats[1].id",
    "group id duplicate, careerStats.groups[1].id",
    "group id is the played id, careerStats.played.id",
    "heading missing, careerStats.heading",
    "heading without placeholder, careerStats.heading",
    "heading with placeholder twice, careerStats.heading",
    "played missing, careerStats.played",
    "played not an object, careerStats.played",
    "played id bad, careerStats.played.id",
    "played one without placeholder, careerStats.played.one",
    "played other missing, careerStats.played.other",
    "played unknown key, careerStats.played.zero",
    "group label blank, careerStats.groups[0].label",
    "group fields empty, careerStats.groups[1].fields",
    "field id bad, careerStats.groups[0].fields[1].id",
    "field label long, careerStats.groups[0].fields[0].label",
    "field id duplicate in group, careerStats.groups[0].fields[1].id",
    "unknown key, careerStats.colour"
  })
  void aBadBlockFailsLoadingNamingTheField(String defect, String field) throws Exception {
    var failure =
        failWith(
            block -> {
              var formats = (ArrayNode) block.get("formats");
              var groups = (ArrayNode) block.get("groups");
              switch (defect) {
                case "formats missing" -> block.remove("formats");
                case "formats empty" -> formats.removeAll();
                case "groups missing" -> block.remove("groups");
                case "groups empty" -> groups.removeAll();
                case "emptyState missing" -> block.remove("emptyState");
                case "emptyState blank" -> block.put("emptyState", "  ");
                case "emptyState markup" -> block.put("emptyState", "<b>none</b>");
                case "format id bad" -> ((ObjectNode) formats.get(0)).put("id", "Bad Id");
                case "format label blank" -> ((ObjectNode) formats.get(1)).put("label", "");
                case "format id duplicate" -> ((ObjectNode) formats.get(1)).put("id", "a");
                case "group id duplicate" -> ((ObjectNode) groups.get(1)).put("id", "g1");
                case "group id is the played id" -> ((ObjectNode) groups.get(0)).put("id", "games");
                case "heading missing" -> block.remove("heading");
                case "heading without placeholder" -> block.put("heading", "Career");
                case "heading with placeholder twice" ->
                    block.put("heading", "{format} and {format}");
                case "played missing" -> block.remove("played");
                case "played not an object" -> block.put("played", "games");
                case "played id bad" -> ((ObjectNode) block.get("played")).put("id", "Games");
                case "played one without placeholder" ->
                    ((ObjectNode) block.get("played")).put("one", "game");
                case "played other missing" -> ((ObjectNode) block.get("played")).remove("other");
                case "played unknown key" -> ((ObjectNode) block.get("played")).put("zero", "none");
                case "group label blank" -> ((ObjectNode) groups.get(0)).put("label", " ");
                case "group fields empty" -> ((ArrayNode) groups.get(1).get("fields")).removeAll();
                case "field id bad" ->
                    ((ObjectNode) groups.get(0).get("fields").get(1)).put("id", "a.b");
                case "field label long" ->
                    ((ObjectNode) groups.get(0).get("fields").get(0))
                        .put("label", "this label is far too long");
                case "field id duplicate in group" ->
                    ((ObjectNode) groups.get(0).get("fields").get(1)).put("id", "x");
                case "unknown key" -> block.put("colour", "red");
                default -> throw new IllegalArgumentException(defect);
              }
            });

    assertThat(failure.violations())
        .anySatisfy(
            v -> {
              assertThat(v.check()).isEqualTo("career-stats");
              assertThat(v.message()).contains(field);
            });
  }

  @Test
  void aBlockThatIsNotAnObjectFails() throws Exception {
    var root = stubWith(null);
    root.put("careerStats", "nope");
    write(root);

    assertThat(loadFailure(dir).violations())
        .anySatisfy(v -> assertThat(v.message()).contains("careerStats"));
  }
}
