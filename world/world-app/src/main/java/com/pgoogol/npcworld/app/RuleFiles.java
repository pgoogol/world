package com.pgoogol.npcworld.app;

import com.pgoogol.npcworld.core.PopulationConfig;
import com.pgoogol.npcworld.core.rules.RuleSet;
import com.pgoogol.npcworld.core.rules.RuleSetReader;
import com.pgoogol.npcworld.core.rules.RuleValidator;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

/** Stage 4: a rule set from a JSON or YAML file, through the closed list. */
public final class RuleFiles {

    private RuleFiles() {
    }

    /** The rule set in the file; any problem with it ends in an exception that names every error. */
    public static RuleSet read(Path file, PopulationConfig population) throws IOException {
        Object tree;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            tree = new Yaml().load(reader);
        } catch (YAMLException malformed) {
            throw new IllegalArgumentException(file + " is neither JSON nor YAML: " + malformed.getMessage(), malformed);
        }
        RuleValidator.Validation validation = RuleSetReader.read(tree, population);
        if (!validation.ok()) {
            throw new IllegalArgumentException(file + " was rejected:\n  " + validation.errors().stream()
                    .map(Object::toString).collect(Collectors.joining("\n  ")));
        }
        return validation.ruleSet();
    }
}
