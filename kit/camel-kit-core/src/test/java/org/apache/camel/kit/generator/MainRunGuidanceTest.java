/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.kit.generator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.dsl.yaml.validator.CamelYamlParser;
import org.apache.camel.kit.config.AgentConfig;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.output.Printer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.*;

class MainRunGuidanceTest {

    private static final Pattern RUN_COMMAND = Pattern.compile(
            "`((?:jbang camel@apache/camel|camel) run(?: [^`\\n]+)?)`");

    @TempDir
    Path tempDir;

    static Stream<String> agents() {
        return AgentRegistry.names().stream().sorted();
    }

    @Test
    void environmentProbeRouteParsesWithCamel() throws Exception {
        String guide;
        try (var resource = getClass().getResourceAsStream("/skills/camel-execute/guides/environment-probe.md")) {
            assertNotNull(resource);
            guide = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        var yaml = Pattern.compile("#### Route YAML.*?```yaml\\n(.*?)```", Pattern.DOTALL).matcher(guide);
        assertTrue(yaml.find(), "Missing probe route example");
        Path route = tempDir.resolve("probe-route.camel.yaml");
        Files.writeString(route, yaml.group(1));
        assertEquals(List.of(), new CamelYamlParser().parse(route.toFile()));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs({
            org.junit.jupiter.api.condition.OS.LINUX, org.junit.jupiter.api.condition.OS.MAC})
    void launcherTemplateRunsOnlyTheMatchingDistributionWithSeparateRouteArguments() throws Exception {
        String guide;
        try (var in = getClass().getResourceAsStream("/skills/camel-implement/guides/run-script.md")) {
            guide = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String script = guide.split("```bash\n", 2)[1].split("```", 2)[0]
                .replace("{project.camelVersion}", "4.22.1").replace("{route-file-1}", "order route");
        Path run = tempDir.resolve("run.sh");
        Files.writeString(run, script);
        Path launcher = tempDir.resolve("selected launcher");
        Files.writeString(launcher, """
                #!/bin/sh
                if [ "$1" = --version ]; then
                  echo "$ENTRY" >&2
                  echo "$VERSION"
                else
                  printf '%s\\n' "$@" > args
                fi
                """);
        assertTrue(launcher.toFile().setExecutable(true));
        var builder = new ProcessBuilder("bash", run.toString()).directory(tempDir.toFile()).redirectErrorStream(true);
        builder.environment().put("CAMEL_KIT_LAUNCHER", launcher.toString());
        builder.environment().put("VERSION", "4.24.0");
        assertEquals(1, builder.start().waitFor());
        builder.environment().put("VERSION", "4.22.1");
        builder.environment().put("ENTRY", "sun.java.command = main.CamelJBang --version");
        assertEquals(1, builder.start().waitFor());
        assertFalse(Files.exists(tempDir.resolve("args")));
        builder.environment().put("ENTRY",
                "sun.java.command = org.apache.camel.dsl.jbang.launcher.CamelLauncher --version");
        assertEquals(0, builder.start().waitFor());
        assertEquals(List.of("run", "order route.camel.yaml", "{route-file-N}.camel.yaml", "{xslt-file-1}.xsl",
                "{xslt-file-N}.xsl", "--properties=application.properties"),
                Files.readAllLines(tempDir.resolve("args")));
    }

    @ParameterizedTest
    @MethodSource("agents")
    void installedMainCommandsUseJBangAndKeepTheProjectVersion(String agentName) throws Exception {
        AgentConfig agent = AgentRegistry.get(agentName);
        Path project = tempDir.resolve(agentName);
        Path skills = project.resolve(agent.skillsDirectory());
        Path commands = agent.generatesCommandStubs() ? project.resolve(agent.commandDirectory()) : skills;
        InitContext context = new InitContext(
                agent, agentName, commands, skills, project, "camel-kit", Printer.noop());
        AgentGeneratorFactory.create(agentName).generate(context);

        for (String guide : List.of(
                "camel-execute/guides/environment-probe.md",
                "camel-verify/guides/error-taxonomy.md",
                "camel-migrate/SKILL.md")) {
            String content = Files.readString(skills.resolve(guide));
            var matches = RUN_COMMAND.matcher(content).results().map(match -> match.group(1)).toList();
            assertEquals(1, matches.size(), guide + " must contain one executable Main command");
            String command = matches.getFirst();
            assertTrue(command.startsWith("jbang camel@apache/camel run "), guide);
            assertTrue(List.of(command.split("\\s+")).contains("--camel-version={project.camelVersion}"),
                    guide + " must preserve the project version in the command, not just the prose");
            assertTrue(command.contains("--properties=application.properties"), guide);
            if (!guide.startsWith("camel-execute/")) {
                assertTrue(command.contains("run {ROUTE_FILES} {XSL_FILES} "),
                        guide + " must preserve route and XSLT inputs during installation");
            }
        }
        String runRule = Files.readAllLines(project.resolve("AGENTS.md")).stream()
                .filter(line -> line.startsWith("5. Passing the schema check"))
                .findFirst().orElseThrow();
        assertFalse(runRule.contains("`camel run`"));
        assertTrue(runRule.contains("`" + agent.skillsDirectory() + "/camel-implement/guides/run-script.md`"),
                "AGENTS.md must route Main startup to the installed run-script guide");
    }
}
