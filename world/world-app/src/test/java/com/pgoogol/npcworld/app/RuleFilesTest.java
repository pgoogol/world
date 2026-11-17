package com.pgoogol.npcworld.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.Season;
import com.pgoogol.npcworld.core.rules.Effect;
import com.pgoogol.npcworld.core.rules.RuleSet;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Step 4.3: the judge's rule files, JSON or YAML, through the closed list. */
class RuleFilesTest {

    private static final PopulationConfig POPULATION = new PopulationConfig(true, false, 4, 50, 10, 5, 200);

    @Test
    void jsonFileIsRead(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("rules.json");
        Files.writeString(file, """
                {"version": 1, "rules": [{"effect": "ration", "params": {"max_portions": 0, "period_ticks": 10},
                                          "when": {"season": "winter"}}]}""");

        RuleSet rules = RuleFiles.read(file, POPULATION);

        assertThat(rules.rule(Effect.RATION).orElseThrow().when().season()).isEqualTo(Season.WINTER);
    }

    @Test
    void yamlFileIsReadTheSameWay(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("rules.yaml");
        Files.writeString(file, """
                version: 1
                rules:
                  - effect: deposit_surplus
                    params: {keep: 1}
                """);

        assertThat(RuleFiles.read(file, POPULATION).rule(Effect.DEPOSIT_SURPLUS)).isPresent();
    }

    @Test
    void aRejectedFileNamesEveryError(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("rules.json");
        Files.writeString(file, "{\"version\": 1, \"score\": 99, \"rules\": [{\"effect\": \"set_score\"}]}");

        assertThatThrownBy(() -> RuleFiles.read(file, POPULATION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UNKNOWN_FIELD at score")
                .hasMessageContaining("UNKNOWN_EFFECT at rules[0].effect");
    }

    @Test
    void textThatIsNotAFormatIsRejected(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("rules.json");
        Files.writeString(file, "{\"version\": [1, \"rules\":");

        assertThatThrownBy(() -> RuleFiles.read(file, POPULATION)).isInstanceOf(IllegalArgumentException.class);
    }
}
