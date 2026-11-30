package com.paddleup;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * AC-1: no main source outside the provider zone {@code packs/adapter} holds a string literal equal
 * to a pack, role, stat or event id, an adapter key or a provider host. Core learns those from a
 * pack; only an adapter may name a provider.
 */
class CoreAgnosticTest {

  private static final Path MAIN = Path.of("src/main/java/com/paddleup");
  private static final Path ZONE = MAIN.resolve("packs/adapter");
  private static final List<Path> PACK_DIRS =
      List.of(
          Path.of("../packs"),
          Path.of("src/test/resources/packs"),
          Path.of("src/test/resources/packs-adapter"));

  private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
  private static final Pattern COMMENTS =
      Pattern.compile("/\\*.*?\\*/|(?<!:)//[^\\n]*", Pattern.DOTALL);
  private static final Pattern HOST = Pattern.compile("https?://([A-Za-z0-9.-]+)");

  /** Pack, role, stat and event-type ids and adapter keys of every pack file under the dirs. */
  static Set<String> packIds(List<Path> dirs) throws IOException {
    var mapper = new ObjectMapper();
    var ids = new TreeSet<String>();
    for (Path dir : dirs) {
      if (!Files.isDirectory(dir)) {
        continue;
      }
      try (Stream<Path> files = Files.walk(dir)) {
        for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
          JsonNode pack = mapper.readTree(file.toFile());
          add(ids, pack.get("id"));
          add(ids, pack.get("adapterKey"));
          for (JsonNode role : pack.path("roles")) {
            add(ids, role.get("id"));
          }
          for (JsonNode stat : pack.path("statSchema")) {
            add(ids, stat.get("id"));
            for (JsonNode type : stat.path("eventTypes")) {
              add(ids, type);
            }
          }
        }
      }
    }
    return ids;
  }

  /** Every host named by a URL in the sources under the zone, e.g. the provider's API host. */
  static Set<String> zoneHosts(Path zone) throws IOException {
    var hosts = new TreeSet<String>();
    if (!Files.isDirectory(zone)) {
      return hosts;
    }
    try (Stream<Path> files = Files.walk(zone)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        Matcher m = HOST.matcher(Files.readString(file));
        while (m.find()) {
          hosts.add(m.group(1));
        }
      }
    }
    return hosts;
  }

  private static void add(Set<String> ids, JsonNode node) {
    if (node != null && node.isTextual() && !node.asText().isBlank()) {
      ids.add(node.asText());
    }
  }

  /** One line per literal under {@code root} outside {@code zone} that equals or holds a name. */
  static List<String> violations(Path root, Path zone, Set<String> ids, Set<String> hosts)
      throws IOException {
    var found = new ArrayList<String>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        if (file.startsWith(zone)) {
          continue;
        }
        String code = COMMENTS.matcher(Files.readString(file)).replaceAll("");
        Matcher m = LITERAL.matcher(code);
        while (m.find()) {
          String text = m.group(1);
          boolean hostHit = hosts.stream().anyMatch(text::contains);
          if (ids.contains(text) || hostHit) {
            found.add(file.getFileName() + " has the literal " + m.group());
          }
        }
      }
    }
    return found;
  }

  @Test
  void thePacksYieldIdsKeysAndTheZoneYieldsHosts() throws IOException {
    assertThat(packIds(PACK_DIRS))
        .contains("cricket-t20", "stub-football", "BAT", "runs", "goals", "stub-feed");
    assertThat(zoneHosts(ZONE)).isNotNull();
  }

  @Test
  void coreMainSourcesOutsideTheProviderZoneNameNoPackProviderOrHost() throws IOException {
    assertThat(violations(MAIN, ZONE, packIds(PACK_DIRS), zoneHosts(ZONE))).isEmpty();
  }

  @Test
  void aPlantedNameIsCaughtOutsideTheZoneButNotInsideIt(@TempDir Path dir) throws IOException {
    Path zone = Files.createDirectories(dir.resolve("packs/adapter/feed"));
    Path core = Files.createDirectories(dir.resolve("rooms/service"));
    Files.writeString(
        zone.resolve("Adapter.java"),
        "class Adapter { String key = \"stub-feed\"; String u = \"https://api.feed.test/v1\"; }\n");
    Files.writeString(
        core.resolve("Bad.java"),
        "class Bad { String a = \"stub-feed\"; String b = \"https://api.feed.test/v1/x\";"
            + " String ok = \"edit\"; }\n");
    Files.writeString(
        core.resolve("Fine.java"), "class Fine { // \"stub-feed\"\n String s = \"x\"; }\n");
    Set<String> ids = Set.of("stub-feed");

    var found =
        violations(dir, dir.resolve("packs/adapter"), ids, zoneHosts(dir.resolve("packs/adapter")));

    assertThat(found).hasSize(2).allMatch(l -> l.startsWith("Bad.java"));
  }
}
