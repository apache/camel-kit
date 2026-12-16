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
package org.apache.camel.kit;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.kit.jbang.CamelKitPlugin;
import org.apache.camel.kit.output.SystemPrinter;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelKitCommandParityTest {

    private static final Set<String> PUBLIC_SKILLS
            = Set.of("camel-start", "camel-brainstorm", "camel-migrate", "camel-plan",
                    "camel-execute", "camel-validate", "camel-ship", "camel-knowledge", "camel-debug",
                    "camel-citrus", "camel-prototype");

    @TempDir
    Path tempDir;

    @Tag("cli-compat")
    @Test
    void bob2InitAndRegenerationExposeTheSamePublicSkills() throws Exception {
        CamelKitMain standaloneMain = new CamelKitMain(new SystemPrinter());
        standaloneMain.disableTui();
        CommandRunner standalone = CamelKitMain.commandLine(standaloneMain);
        CamelJBangMain main = new CamelJBangMain();
        Path standaloneDir = tempDir.resolve("standalone");
        Path pluginDir = tempDir.resolve("plugin");

        for (int initialization = 0; initialization < 2; initialization++) {
            assertEquals(0, standalone.execute("init", standaloneDir.toString(), "--ai", "bob2",
                    "--silent", "--no-fetch", "--force"));
            assertEquals(0, main.run(pluginCommands(main), "kit", "init", pluginDir.toString(), "--ai", "bob2",
                    "--silent", "--no-fetch", "--force"));
            assertEquals("camel-kit", loadConfig(standaloneDir).getProperty("project.command-prefix"));
            assertEquals("camel kit", loadConfig(pluginDir).getProperty("project.command-prefix"));
            for (String name : PUBLIC_SKILLS) {
                String relative = ".bob/skills/" + name + "/SKILL.md";
                String skill = Files.readString(standaloneDir.resolve(relative));
                String pluginSkill = Files.readString(pluginDir.resolve(relative));
                assertTrue(skill.contains("\nuser-invocable: true\n"), name);
                assertEquals(skill.replace("camel kit", "camel-kit"), pluginSkill.replace("camel kit", "camel-kit"),
                        name);
            }
        }
    }

    @Tag("cli-compat")
    @Test
    void pluginForwardsWithCitrusMcpOption() throws Exception {
        CamelKitMain standaloneMain = new CamelKitMain(new SystemPrinter());
        standaloneMain.disableTui();
        CommandRunner standalone = CamelKitMain.commandLine(standaloneMain);
        CamelJBangMain main = new CamelJBangMain();

        Path standaloneDefault = tempDir.resolve("standalone-default");
        Path pluginDefault = tempDir.resolve("plugin-default");
        Path standaloneCitrus = tempDir.resolve("standalone-citrus");
        Path pluginCitrus = tempDir.resolve("plugin-citrus");

        assertEquals(0, standalone.execute("init", standaloneDefault.toString(), "--ai", "bob2",
                "--silent", "--no-fetch"));
        assertEquals(0, main.run(pluginCommands(main), "kit", "init", pluginDefault.toString(), "--ai", "bob2",
                "--silent", "--no-fetch"));
        assertEquals(0, standalone.execute("init", standaloneCitrus.toString(), "--ai", "bob2",
                "--silent", "--no-fetch", "--with-citrus-mcp"));
        assertEquals(0, main.run(pluginCommands(main), "kit", "init", pluginCitrus.toString(), "--ai", "bob2",
                "--silent", "--no-fetch", "--with-citrus-mcp"));

        Properties defaultProps = loadConfig(standaloneDefault);
        Properties pluginDefaultProps = loadConfig(pluginDefault);
        Properties citrusProps = loadConfig(standaloneCitrus);
        Properties pluginCitrusProps = loadConfig(pluginCitrus);

        assertEquals("false", defaultProps.getProperty("citrus.mcp.enabled"));
        assertEquals("false", pluginDefaultProps.getProperty("citrus.mcp.enabled"));
        assertEquals("true", citrusProps.getProperty("citrus.mcp.enabled"));
        assertEquals("true", pluginCitrusProps.getProperty("citrus.mcp.enabled"));

        String defaultMcp = Files.readString(standaloneDefault.resolve(".bob/mcp.json"));
        String citrusMcp = Files.readString(standaloneCitrus.resolve(".bob/mcp.json"));
        String pluginCitrusMcp = Files.readString(pluginCitrus.resolve(".bob/mcp.json"));
        assertFalse(defaultMcp.contains("\"citrus\""), "Default init must not include citrus MCP server");
        assertTrue(citrusMcp.contains("\"citrus\""), "Standalone --with-citrus-mcp must include citrus");
        assertTrue(pluginCitrusMcp.contains("\"citrus\""), "Plugin --with-citrus-mcp must include citrus");
    }

    @Test
    void pluginForwardsTheExistingProjectOptions() throws Exception {
        CamelKitMain standaloneMain = new CamelKitMain(new SystemPrinter());
        standaloneMain.disableTui();
        CommandRunner standalone = CamelKitMain.commandLine(standaloneMain);
        CamelJBangMain main = new CamelJBangMain();

        // --dry-run: nothing is written
        for (String[] entry : new String[][]{{"standalone-dry"}, {"plugin-dry"}}) {
            Path dir = existingProject(entry[0], "#!/bin/sh\nexit 0\n");
            int exit = entry[0].startsWith("plugin")
                    ? main.run(pluginCommands(main), "kit", "init", dir.toString(), "--ai", "bob2", "--silent",
                            "--no-fetch",
                            "--force",
                            "--dry-run")
                    : standalone.execute("init", dir.toString(), "--ai", "bob2", "--silent", "--no-fetch", "--force",
                            "--dry-run");
            assertEquals(0, exit, entry[0]);
            assertFalse(Files.exists(dir.resolve(".camel-kit")), entry[0] + ": --dry-run must not write anything");
        }

        // --record-baseline: the project's own wrapper is run and the result is recorded
        for (String name : new String[]{"standalone-baseline", "plugin-baseline"}) {
            // The wrapper must produce fresh Surefire reports for the baseline to be recorded as "passed"
            Path dir = existingProject(name, """
                    #!/bin/sh
                    touch mvnw-was-run
                    mkdir -p target/surefire-reports
                    cat > target/surefire-reports/TEST-com.example.RouteTest.xml <<'XML'
                    <testsuite name="com.example.RouteTest" tests="1">
                      <testcase classname="com.example.RouteTest" name="testRoute"/>
                    </testsuite>
                    XML
                    exit 0
                    """);
            int exit = name.startsWith("plugin")
                    ? main.run(pluginCommands(main), "kit", "init", dir.toString(), "--ai", "bob2", "--silent",
                            "--no-fetch",
                            "--force",
                            "--record-baseline")
                    : standalone.execute("init", dir.toString(), "--ai", "bob2", "--silent", "--no-fetch", "--force",
                            "--record-baseline");
            assertEquals(0, exit, name);
            assertTrue(Files.exists(dir.resolve("mvnw-was-run")), name + ": --record-baseline must run the wrapper");
            assertEquals("passed", loadConfig(dir).getProperty("project.baselineTestStatus"), name);
        }

        // --record-baseline with exit 0 but no reports: recorded as not_run
        for (String name : new String[]{"standalone-no-reports", "plugin-no-reports"}) {
            Path dir = existingProject(name, "#!/bin/sh\ntouch mvnw-was-run\nexit 0\n");
            int exit = name.startsWith("plugin")
                    ? main.run(pluginCommands(main), "kit", "init", dir.toString(), "--ai", "bob2", "--silent",
                            "--no-fetch",
                            "--force",
                            "--record-baseline")
                    : standalone.execute("init", dir.toString(), "--ai", "bob2", "--silent", "--no-fetch", "--force",
                            "--record-baseline");
            assertEquals(0, exit, name);
            assertTrue(Files.exists(dir.resolve("mvnw-was-run")), name + ": --record-baseline must run the wrapper");
            assertEquals("not_run", loadConfig(dir).getProperty("project.baselineTestStatus"),
                    name + ": exit 0 without fresh reports must record not_run");
        }

        for (String name : new String[]{"standalone-selected", "plugin-selected"}) {
            Path dir = existingProject(name, "#!/bin/sh\n# ORIGINAL\n");
            Files.writeString(dir.resolve("mvnw.cmd"), "@REM keep this wrapper\r\n");
            int exit = name.startsWith("plugin")
                    ? main.run(pluginCommands(main), "kit", "init", dir.toString(), "--ai", "bob2", "--silent",
                            "--no-fetch",
                            "--force", "--replace", "mvnw")
                    : standalone.execute("init", dir.toString(), "--ai", "bob2", "--silent", "--no-fetch",
                            "--force", "--replace", "mvnw");
            assertEquals(0, exit, name);
            assertFalse(Files.readString(dir.resolve("mvnw")).contains("ORIGINAL"), name);
            assertEquals("@REM keep this wrapper\r\n", Files.readString(dir.resolve("mvnw.cmd")), name);
        }

        // without --replace-wrapper the project's wrapper is kept; with it, it is replaced
        for (String name : new String[]{"standalone-keep", "plugin-keep"}) {
            Path dir = existingProject(name, "#!/bin/sh\n# ORIGINAL\n");
            int exit = name.startsWith("plugin")
                    ? main.run(pluginCommands(main), "kit", "init", dir.toString(), "--ai", "bob2", "--silent",
                            "--no-fetch",
                            "--force")
                    : standalone.execute("init", dir.toString(), "--ai", "bob2", "--silent", "--no-fetch", "--force");
            assertEquals(0, exit, name);
            assertTrue(Files.readString(dir.resolve("mvnw")).contains("ORIGINAL"), name);
        }
        for (String name : new String[]{"standalone-replace", "plugin-replace"}) {
            Path dir = existingProject(name, "#!/bin/sh\n# ORIGINAL\n");
            int exit = name.startsWith("plugin")
                    ? main.run(pluginCommands(main), "kit", "init", dir.toString(), "--ai", "bob2", "--silent",
                            "--no-fetch",
                            "--force",
                            "--replace-wrapper")
                    : standalone.execute("init", dir.toString(), "--ai", "bob2", "--silent", "--no-fetch", "--force",
                            "--replace-wrapper");
            assertEquals(0, exit, name);
            assertFalse(Files.readString(dir.resolve("mvnw")).contains("ORIGINAL"),
                    name + ": --replace-wrapper must replace the project's wrapper");
        }
    }

    private Path existingProject(String name, String wrapperScript) throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve(name));
        Files.writeString(dir.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId>
                  <artifactId>existing</artifactId>
                  <version>1.0.0</version>
                  <properties><camel.version>4.8.0</camel.version></properties>
                  <dependencies>
                    <dependency>
                      <groupId>org.apache.camel</groupId>
                      <artifactId>camel-main</artifactId>
                      <version>${camel.version}</version>
                    </dependency>
                  </dependencies>
                </project>
                """);
        Files.createDirectories(dir.resolve("src/main/resources/camel"));
        Files.writeString(dir.resolve("src/main/resources/camel/r.yaml"),
                "- route:\n    id: r\n    from:\n      uri: timer:t\n      steps:\n        - log: hi\n");
        Files.createDirectories(dir.resolve("src/test/java/com/example"));
        Files.writeString(dir.resolve("src/test/java/com/example/RouteTest.java"),
                "package com.example;\nclass RouteTest {\n}\n");
        Path wrapper = dir.resolve("mvnw");
        Files.writeString(wrapper, wrapperScript);
        wrapper.toFile().setExecutable(true);
        return dir;
    }

    private Properties loadConfig(Path workspace) throws Exception {
        Properties config = new Properties();
        try (var input = Files.newInputStream(workspace.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        return config;
    }

    @Tag("cli-compat")
    @ParameterizedTest
    @CsvSource({"false,bob2", "true,bob2", "false,copilot", "true,copilot", "false,claude", "true,claude"})
    void nativeInitAndRegenerationDetectThePrefixInSeparateProcesses(boolean plugin, String agent) throws Exception {
        Path workspace = tempDir.resolve("workspace");
        String expectedPrefix = plugin ? "camel kit" : "camel-kit";
        // Neither the process name nor its argument file identifies the Kit entry point.
        Path arguments = tempDir.resolve("java.args");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Files.writeString(arguments,
                "-Dfile.encoding=UTF-8\n-Dstdout.encoding=UTF-8\n-Dstderr.encoding=UTF-8\n--class-path\n"
                                     + quoteJavaArgument(classpath) + "\n"
                                     + InitProcess.class.getName() + "\n" + plugin + "\n"
                                     + quoteJavaArgument(workspace.toString()) + "\n" + agent + "\n");

        for (int initialization = 0; initialization < 2; initialization++) {
            Path log = tempDir.resolve("init-" + initialization + ".log");
            Process process = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "@" + arguments)
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Initialization process timed out: " + log);
                assertEquals(0, process.exitValue(), Files.readString(log));
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }

            Properties config = new Properties();
            try (var input = Files.newInputStream(workspace.resolve(".camel-kit/config.properties"))) {
                config.load(input);
            }
            assertEquals(expectedPrefix, config.getProperty("project.command-prefix"));
            for (String name : PUBLIC_SKILLS) {
                String skillsRoot = switch (agent) {
                    case "bob2" -> ".bob/skills/";
                    case "copilot" -> ".github/skills/";
                    default -> ".claude/skills/";
                };
                String skill = Files.readString(workspace.resolve(skillsRoot + name + "/SKILL.md"));
                assertFalse(skill.contains("\nuser-invocable: false\n"), name);
                if (agent.equals("bob2")) {
                    assertTrue(skill.contains("\nuser-invocable: true\n"), name);
                }
                if (name.equals("camel-ship")) {
                    assertTrue(skill.contains(
                            expectedPrefix + " ship --backend " + agent + "-native --json"));
                }
            }
        }
    }

    private static String quoteJavaArgument(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    public static class InitProcess {
        public static void main(String[] args) {
            ToIntFunction<String[]> execute;
            boolean plugin = Boolean.parseBoolean(args[0]);
            var invocation
                    = new ArrayList<>(List.of("init", args[1], "--ai", args[2], "--silent", "--no-fetch", "--force"));
            if (plugin) {
                CamelJBangMain main = new CamelJBangMain();
                var command = new CommandTree(main);
                new CamelKitPlugin().customize(command, main);
                execute = argv -> main.run(command, argv);
                invocation.add(0, "kit");
            } else {
                CamelKitMain main = new CamelKitMain();
                if (System.console() == null && (main.getTerminal() != null || main.isTuiEnabled())) {
                    throw new AssertionError("Redirected CLI must not acquire an interactive terminal");
                }
                var command = CamelKitMain.commandLine(main);
                execute = command::execute;
            }
            System.exit(execute.applyAsInt(invocation.toArray(String[]::new)));
        }
    }

    // The Camel host creates fresh commands for each CLI invocation, including nested runs.
    private static CommandTree pluginCommands(CamelJBangMain main) {
        var command = new CommandTree(main);
        new CamelKitPlugin().customize(command, main);
        return command;
    }

    @Tag("cli-compat")
    @Test
    void pluginRegistersStandaloneCommandSurface() {
        CamelJBangMain main = new CamelJBangMain();
        CommandTree pluginRoot = new CommandTree(main);
        new CamelKitPlugin().customize(pluginRoot, main);

        assertEquals(
                CamelKitMain.commandLine(new CamelKitMain(new SystemPrinter())).parser().getAllChildParsers().stream()
                        .map(p -> p.getProcessedCommand().name()).collect(Collectors.toSet()),
                pluginRoot.getSubcommands().get("kit").getSubcommands().keySet());
    }
}
