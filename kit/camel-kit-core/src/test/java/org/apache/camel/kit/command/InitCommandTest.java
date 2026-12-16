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
package org.apache.camel.kit.command;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import org.apache.camel.kit.CamelKitMain;
import org.apache.camel.kit.CommandRunner;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.generator.InvalidAgentConfigurationException;
import org.apache.camel.kit.output.Printer;
import org.apache.camel.kit.service.InitRequest;
import org.apache.camel.kit.service.InitResult;
import org.apache.camel.kit.service.InitService;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class InitCommandTest {

    @Test
    void defaultsToBob2WhenAgentOptionIsOmitted() throws Exception {
        InitCommand command = new InitCommand(new CamelKitMain());

        new CommandRunner(command).parse("orders");

        assertEquals("bob2", command.ai);
    }

    @Test
    void nextStepsUseCurrentSkillRouterCommands() throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        CamelKitMain main = new CamelKitMain();
        main.setOut(printer);

        InitCommand command = new InitCommand(main);
        command.printNextSteps("orders", AgentRegistry.get("claude").name(), "claude");

        String output = printer.output();
        assertTrue(output.contains("/camel-start"));
        assertTrue(output.contains("/camel-migrate"));
        assertTrue(output.contains("/camel-debug"));
        assertTrue(output.contains("/camel-knowledge"));
        assertFalse(output.contains("/camel-design"));
        assertFalse(output.contains("/camel-verify"));
    }

    @Test
    void bob2NextStepsDistinguishShellSkillsAndIdeCommands() throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        CamelKitMain main = new CamelKitMain();
        main.setOut(printer);

        new InitCommand(main).printNextSteps("orders", "Renamed Bob Display", "bob2");

        String output = printer.output();
        assertTrue(output.contains("Bob Shell"));
        assertTrue(output.contains("/skills"));
        assertTrue(output.contains("$camel-start"));
        assertTrue(output.contains("$camel-migrate"));
        assertTrue(output.contains("Bob IDE"));
        assertTrue(output.contains("/camel-start"));
    }

    @Test
    void copilotNextStepsUseSkillsInsteadOfCamelSlashCommands() throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        CamelKitMain main = new CamelKitMain();
        main.setOut(printer);

        InitCommand command = new InitCommand(main);
        command.printNextSteps("orders", "Renamed Copilot Display", "copilot");

        String output = printer.output();
        assertTrue(output.contains("Use the /camel-start skill"));
        assertTrue(output.contains("/skills list"));
        assertTrue(output.contains("/mcp show"));
        assertFalse(output.contains("select camel-start"));
    }

    @Test
    void piNextStepsUseTrustAndSkillInvocation() throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        CamelKitMain main = new CamelKitMain();
        main.setOut(printer);

        InitCommand command = new InitCommand(main);
        command.printNextSteps("orders", "Pi", "pi");

        String output = printer.output();
        assertTrue(output.contains("pi install npm:pi-mcp-adapter@2.11.0"));
        assertTrue(output.contains("/trust"));
        assertTrue(output.contains("/skill:camel-start"));
        assertTrue(output.contains("/mcp status"));
        assertFalse(output.contains("/camel-start  "));
    }

    @Test
    void codexOptionIsAcceptedAndShownInHelp() throws Exception {
        InitCommand command = new InitCommand(new CamelKitMain());
        CommandRunner commandLine = new CommandRunner(command);

        commandLine.parse("orders", "--ai", "codex");

        assertEquals("codex", command.ai);
        assertTrue(commandLine.parser().printHelp().contains("codex"));
    }

    @Test
    void codexNextStepsUseTrustSkillsAndMcpDiscovery() throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        CamelKitMain main = new CamelKitMain();
        main.setOut(printer);

        InitCommand command = new InitCommand(main);
        command.printNextSteps("orders", "OpenAI Codex CLI", "codex");

        String output = printer.output();
        assertTrue(output.contains("trust"));
        assertTrue(output.contains("/skills"));
        assertTrue(output.contains("$camel-start"));
        assertTrue(output.contains("/mcp"));
        assertFalse(output.contains("/camel-start"));
    }

    @Test
    void invalidAgentConfigurationPrintsOneErrorLine(@TempDir Path tempDir) throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        CamelKitMain main = new CamelKitMain() {
            @Override
            public void printBanner() {
                // Keep this command-level error-path test independent of terminal image support.
            }
        };
        main.disableTui();
        main.setOut(printer);
        InitService failingService = new InitService() {
            @Override
            public InitResult initialize(InitRequest request) throws Exception {
                throw new InvalidAgentConfigurationException(
                        "existing opencode.json is not valid JSON or JSONC");
            }
        };
        InitCommand command = new InitCommand(main, failingService);
        command.projectName = tempDir.resolve("orders").toString();
        command.ai = "opencode";
        command.citrusVersion = "default";
        command.noFetch = true;

        int exitCode = command.doCall();

        assertEquals(1, exitCode);
        assertEquals(1, printer.output().lines()
                .filter(line -> line.contains("existing opencode.json"))
                .count());
        assertFalse(printer.output().contains("InvalidAgentConfigurationException"));
        assertFalse(printer.output().contains("\tat "));
    }

    @Test
    @Tag("cli-compat")
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void initNamesTheDirectoryMissingSearchPermission(@TempDir Path project) throws Exception {
        Path dir = Files.createDirectories(project.resolve(".claude/skills/shared/sub"));
        Files.createDirectory(dir.resolve("deep"));
        var permissions = Files.getPosixFilePermissions(dir);
        try {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rw-r--r--"));
            assumeFalse(Files.isExecutable(dir), "The current user can bypass search permissions");
            assertPreflightError(project, "Cannot inspect " + dir + ". Restore read and search permissions and retry.");
        } finally {
            Files.setPosixFilePermissions(dir, permissions);
        }
    }

    @Test
    @Tag("cli-compat")
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void initReportsALinkedSkillsDirectory(@TempDir Path project) throws Exception {
        Path link = Files.createDirectory(project.resolve(".claude")).resolve("skills");
        Files.createSymbolicLink(link, Files.createDirectory(project.resolve("stored-skills")));
        assertPreflightError(project, "Initialization aborted: Refusing generated path through symbolic link: " + link);
    }

    private static void assertPreflightError(Path project, String message) throws Exception {
        for (boolean preview : new boolean[]{false, true}) {
            CapturingPrinter printer = new CapturingPrinter();
            InitCommand command = initCommand(project, printer);
            command.dryRun = preview;
            assertEquals(1, command.doCall(), printer.output());
            assertEquals(1, printer.output().lines().filter(line -> line.contains("Error: " + message)).count(),
                    printer.output());
            assertFalse(printer.output().contains("\tat "), printer.output());
            assertFalse(Files.exists(project.resolve(".camel-kit")));
        }
    }

    @Test
    void existingAgentsMdDoesNotBlockAdoptionAndIsPreserved(@TempDir Path tempDir) throws Exception {
        Path project = tempDir.resolve("orders");
        Files.createDirectories(project);
        Files.writeString(project.resolve("AGENTS.md"), "# Team rules\n");
        Files.writeString(project.resolve("mvnw"), "#!/bin/sh\n# project wrapper\n");
        CapturingPrinter printer = new CapturingPrinter();

        int exitCode = initCommand(project, printer).doCall();

        assertEquals(0, exitCode, printer.output());
        String agentsMd = Files.readString(project.resolve("AGENTS.md"));
        assertTrue(agentsMd.startsWith("# Team rules\n"), agentsMd);
        assertTrue(agentsMd.contains("camel-start"), agentsMd);
        assertEquals("#!/bin/sh\n# project wrapper\n", Files.readString(project.resolve("mvnw")));
        assertTrue(Files.isDirectory(project.resolve(".camel-kit")));
        assertTrue(printer.output().contains("Existing files preserved"), printer.output());
        assertTrue(printer.output().contains("mvnw"), printer.output());
        // The wrapper has no proposed copy, so the report points to whole-wrapper replacement instead of a merge.
        assertTrue(printer.output().lines().anyMatch(
                line -> line.contains("mvnw") && line.contains("no Camel Kit version saved")), printer.output());
        assertTrue(printer.output().contains("--replace-wrapper"), printer.output());
        assertFalse(printer.output().contains("Merge the Camel Kit version by hand"), printer.output());
        assertFalse(Files.exists(project.resolve(".camel-kit/conflicts/mvnw")));
    }

    @Test
    void mixedMigrationSourcesRequireAnExplicitChoiceDuringInit(@TempDir Path tempDir) throws Exception {
        Path project = Files.createDirectories(tempDir.resolve("mixed-project"));
        Path mule = Files.createDirectories(project.resolve("apps/mule"));
        Files.writeString(mule.resolve("flow.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='orders'/></mule>");
        Path bizTalk = Files.createDirectories(project.resolve("apps/biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                bizTalk.resolve("orders.odx"));
        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(project, printer);
        command.sourcePlatform = "auto";

        assertEquals(1, command.doCall(), printer.output());
        assertTrue(printer.output().contains("Rerun init with one choice: --source-platform mule"),
                printer.output());
        assertTrue(printer.output().contains("--source-platform biztalk"), printer.output());
        assertFalse(Files.exists(project.resolve(".camel-kit/project-graph.json")));
        assertFalse(Files.exists(project.resolve("AGENTS.md")), "Ambiguous init must not partially initialize files");

        InitCommand retry = initCommand(project, new CapturingPrinter());
        retry.sourcePlatform = "biztalk";
        assertEquals(0, retry.doCall(), "The suggested explicit retry must initialize the fresh workspace");
        assertTrue(Files.isRegularFile(project.resolve(".camel-kit/project-graph.json")));
        String oldConfig = Files.readString(project.resolve(".camel-kit/config.properties"));
        assertTrue(oldConfig.contains("project.sourcePlatform=biztalk"), oldConfig);
        assertTrue(oldConfig.contains("project.sourcePath=apps/biztalk"), oldConfig);
        String oldGraph = Files.readString(project.resolve(".camel-kit/project-graph.json"));
        Path muleFlow = Files.createDirectories(project.resolve("apps/mule")).resolve("flow.xml");
        Files.writeString(muleFlow,
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='orders'/></mule>");
        InitCommand forcedAuto = initCommand(project, new CapturingPrinter());
        forcedAuto.force = true;
        forcedAuto.sourcePlatform = "auto";
        assertEquals(1, forcedAuto.doCall());
        assertEquals(oldConfig, Files.readString(project.resolve(".camel-kit/config.properties")));
        assertEquals(oldGraph, Files.readString(project.resolve(".camel-kit/project-graph.json")));
    }

    @Test
    void mixedMigrationPromptShowsMuleExportScopeRatherThanAggregatorRoot(@TempDir Path tempDir) throws Exception {
        Path project = Files.createDirectories(tempDir.resolve("mixed-export"));
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>workspace</artifactId><version>1</version><packaging>pom</packaging></project>
                """);
        Path apps = Files.createDirectories(project.resolve("export/apps"));
        Files.writeString(apps.resolve("flows.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='apps'/></mule>");
        Path jobs = Files.createDirectories(project.resolve("export/jobs"));
        Files.writeString(jobs.resolve("flows.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='jobs'/></mule>");
        Path bizTalk = Files.createDirectories(project.resolve("biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                bizTalk.resolve("orders.odx"));

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(project, printer);
        command.sourcePlatform = "auto";

        assertEquals(1, command.doCall(), printer.output());
        assertTrue(printer.output().contains("--source-platform mule (" + project.resolve("export") + ")"),
                printer.output());
        assertFalse(printer.output().contains("--source-platform mule (" + project + ")"), printer.output());
    }

    @Test
    void mixedMigrationDryRunRequiresTheSameExplicitChoiceBeforePreviewingWrites(@TempDir Path tempDir)
            throws Exception {
        Path project = Files.createDirectories(tempDir.resolve("mixed-dry-run"));
        Path mule = Files.createDirectories(project.resolve("apps/mule"));
        Files.writeString(mule.resolve("flow.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='orders'/></mule>");
        Path bizTalk = Files.createDirectories(project.resolve("apps/biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                bizTalk.resolve("orders.odx"));

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(project, printer);
        command.sourcePlatform = "auto";
        command.dryRun = true;

        assertEquals(1, command.doCall(), printer.output());
        assertTrue(printer.output().contains("Rerun init with one choice"), printer.output());
        assertFalse(Files.exists(project.resolve(".camel-kit")));
        assertFalse(Files.exists(project.resolve("AGENTS.md")));
    }

    @Test
    void selectedEmptyGraphReplacesTheInitialDiscoveryGraph(@TempDir Path tempDir) throws Exception {
        Path project = Files.createDirectories(tempDir.resolve("dataweave-only"));
        Files.writeString(project.resolve("transform-order.dwl"), "%dw 2.0\n%output application/json\n---\n{}\n");
        InitCommand command = initCommand(project, new CapturingPrinter());
        command.sourcePlatform = "biztalk";

        assertEquals(0, command.doCall());
        String config = Files.readString(project.resolve(".camel-kit/config.properties"));
        assertTrue(config.contains("project.sourcePlatform=biztalk"));
        String graph = Files.readString(project.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.contains("\"nodes"));
        assertTrue(graph.contains("\"stats"));
        assertTrue(graph.contains("\"nodes\" : 0") || graph.contains("\"nodes\": 0"), graph);
        assertFalse(graph.contains("dataweave:transform-order.dwl"), graph);
    }

    @Test
    void initSelectsCamelUpgradeAndFuseFromCatalogPackMembership(@TempDir Path tempDir) throws Exception {
        record Fixture(String name, String family, String coordinates, boolean explicit) {
        }
        for (Fixture fixture : java.util.List.of(
                new Fixture("camel2", "camel-upgrade", "<camel.version>2.25.4</camel.version>", false),
                new Fixture("camel3", "camel-upgrade", "<camel.version>3.20.2</camel.version>", false),
                new Fixture("fuse6", "fuse", "<version>6.3.0</version>", true),
                new Fixture("fuse7", "fuse", "<version>7.11.1</version>", false))) {
            Path project = Files.createDirectories(tempDir.resolve(fixture.name()));
            String pom;
            if (fixture.family().equals("fuse")) {
                pom = String.format(Locale.ROOT, """
                        <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>%s</artifactId>
                        <version>1</version><dependencyManagement><dependencies><dependency>
                        <groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                        %s<type>pom</type><scope>import</scope></dependency></dependencies></dependencyManagement>
                        <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies></project>
                        """, fixture.name(), fixture.coordinates());
            } else {
                pom = String.format(Locale.ROOT, """
                        <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>%s</artifactId>
                        <version>1</version><properties>%s</properties><dependencies><dependency>
                        <groupId>org.apache.camel</groupId><artifactId>camel-core</artifactId>
                        <version>${camel.version}</version></dependency></dependencies></project>
                        """, fixture.name(), fixture.coordinates());
            }
            Files.writeString(project.resolve("pom.xml"), pom);
            Path routes = Files.createDirectories(project.resolve("src/main/resources"));
            Files.writeString(routes.resolve("routes.xml"), """
                    <camelContext xmlns="http://camel.apache.org/schema/spring">
                      <route id="%s-route"><from uri="direct:start"/></route>
                    </camelContext>
                    """.replace("%s", fixture.name()));

            CapturingPrinter printer = new CapturingPrinter();
            InitCommand command = initCommand(project, printer);
            if (fixture.explicit()) {
                command.sourcePlatform = fixture.family();
            }
            assertEquals(0, command.doCall(), fixture.name() + ": " + printer.output());
            String config = Files.readString(project.resolve(".camel-kit/config.properties"));
            assertTrue(config.contains("project.sourcePlatform=" + fixture.family()), config);
            Properties savedConfig = new Properties();
            try (var input = Files.newInputStream(project.resolve(".camel-kit/config.properties"))) {
                savedConfig.load(input);
            }
            assertTrue(List.of("", ".").contains(savedConfig.getProperty("project.sourcePath")), config);
            var graph
                    = org.apache.camel.kit.graph.GraphSerializer.read(project.resolve(".camel-kit/project-graph.json"));
            assertTrue(graph.hasNode("route:" + fixture.name() + "-route"));
            assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                    .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))),
                    "The owning module POM must remain inside the selected scope");
            if (fixture.family().equals("fuse")) {
                assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                        .anyMatch(node -> "fuse-springboot-bom".equals(node.properties().get("artifactId"))
                                && fixture.coordinates().contains(node.properties().get("version"))),
                        "Fuse source-version evidence from the imported BOM must remain in the graph");
            } else {
                assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                        .anyMatch(node -> "camel.version".equals(node.properties().get("name"))
                                && fixture.coordinates().contains(node.properties().get("value"))),
                        "Camel source-version property must remain in the graph");
            }
        }
    }

    @Test
    void managedCamelFourBomDoesNotSelectLegacyUpgradePack(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"),
                """
                        <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>modern</artifactId>
                        <version>1</version><dependencyManagement><dependencies><dependency>
                        <groupId>org.apache.camel.springboot</groupId><artifactId>camel-spring-boot-bom</artifactId>
                        <version>4.12.0</version><type>pom</type><scope>import</scope></dependency></dependencies></dependencyManagement>
                        <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies></project>
                        """);
        Path routes = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="modern-route"><from uri="direct:start"/></route>
                </camelContext>
                """);
        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(tempDir, printer);

        assertEquals(0, command.doCall(), printer.output());
        String config = Files.readString(tempDir.resolve(".camel-kit/config.properties"));
        assertFalse(config.contains("project.sourcePlatform=camel-upgrade"), config);
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(tempDir.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.hasNode("route:modern-route"));
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                .anyMatch(node -> "camel-spring-boot-bom".equals(node.properties().get("artifactId"))
                        && "4.12.0".equals(node.properties().get("version"))));
    }

    @Test
    void camelMainFourDependencyDoesNotSelectLegacyUpgradeDuringNormalInit(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>modern-camel-main</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                <version>4.12.0</version></dependency></dependencies></project>
                """);
        Path routes = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="modern-main-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        String config = Files.readString(tempDir.resolve(".camel-kit/config.properties"));
        assertFalse(config.contains("project.sourcePlatform=camel-upgrade"), config);
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(tempDir.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.hasNode("route:modern-main-route"));
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "camel-main".equals(node.properties().get("artifactId"))
                        && "4.12.0".equals(node.properties().get("version"))),
                "Normal init must use the Camel Main dependency version discovered from the POM");
    }

    @Test
    void initAndGraphGenerationAcceptExternallySuppliedJavaConfiguration(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>external-config</artifactId><version>1</version>
                <properties><camel.version>3.20.0</camel.version></properties></project>
                """);
        Path javaSource = Files.createDirectories(tempDir.resolve("src/main/java/example"));
        Files.writeString(javaSource.resolve("EndpointConfig.java"), """
                package example;
                import org.springframework.beans.factory.annotation.Value;
                public class EndpointConfig {
                    @Value("${external.endpoint}") private String endpoint;
                }
                """);
        Path routes = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="external-config-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        StringWriter err = new StringWriter();
        CommandRunner graphCommand = new CommandRunner(new org.apache.camel.kit.command.graph.GraphGenerateCommand());
        graphCommand.setErr(new PrintWriter(err));
        Path graphFile = tempDir.resolve(".camel-kit/project-graph.json");
        assertEquals(0, graphCommand.execute("--project-dir", tempDir.toString(), "-o", graphFile.toString()),
                err.toString());
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(graphFile);
        assertTrue(graph.hasNode("route:external-config-route"));
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                .anyMatch(node -> "external.endpoint".equals(node.properties().get("key"))));

        // The same parser output can occur in a source tree without a POM. Keep graph generation working when
        // configuration nodes have no file provenance and the source-path finder evaluates their metadata.
        Path pomless = Files.createDirectories(tempDir.resolve("pomless"));
        Path pomlessJava = Files.createDirectories(pomless.resolve("src/main/java/example"));
        Files.writeString(pomlessJava.resolve("EndpointConfig.java"), """
                package example;
                import org.springframework.beans.factory.annotation.Value;
                public class EndpointConfig {
                    @Value("${external.endpoint}") private String endpoint;
                }
                """);
        Path pomlessRoutes = Files.createDirectories(pomless.resolve("src/main/resources"));
        Files.writeString(pomlessRoutes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="pomless-external-config-route"><from uri="direct:start"/></route>
                </camelContext>
                """);
        StringWriter pomlessErr = new StringWriter();
        CommandRunner pomlessGraphCommand = new CommandRunner(
                new org.apache.camel.kit.command.graph.GraphGenerateCommand());
        pomlessGraphCommand.setErr(new PrintWriter(pomlessErr));
        Path pomlessGraphFile = pomless.resolve(".camel-kit/project-graph.json");
        assertEquals(0, pomlessGraphCommand.execute("--project-dir", pomless.toString(), "-o",
                pomlessGraphFile.toString()), pomlessErr.toString());
        assertTrue(org.apache.camel.kit.graph.GraphSerializer.read(pomlessGraphFile)
                .hasNode("route:pomless-external-config-route"));
    }

    @Test
    void childCamelBomOverridesParentForSelectionAndStoredVersion(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <dependencyManagement><dependencies><dependency>
                <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                <version>4.12.0</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement></project>
                """);
        Path app = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                <relativePath>../pom.xml</relativePath></parent><artifactId>application</artifactId>
                <dependencyManagement><dependencies><dependency>
                <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                <version>3.20.0</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                <dependencies><dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                </dependency></dependencies></project>
                """);
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="child-bom-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        String config = Files.readString(tempDir.resolve(".camel-kit/config.properties"));
        assertTrue(config.contains("project.sourcePlatform=camel-upgrade"), config);
        assertTrue(config.contains("project.camelVersion=3.20.0"), config);
    }

    @Test
    void inheritedCamelSpringBootBomIsEffectiveForStarterOnlyApplication(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <dependencyManagement><dependencies><dependency>
                <groupId>org.apache.camel.springboot</groupId><artifactId>camel-spring-boot-bom</artifactId>
                <version>4.22.1</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement></project>
                """);
        Path app = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                <relativePath>../pom.xml</relativePath></parent><artifactId>spring-app</artifactId>
                <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies></project>
                """);
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="inherited-spring-boot-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        String config = Files.readString(tempDir.resolve(".camel-kit/config.properties"));
        assertFalse(config.contains("project.sourcePlatform=camel-upgrade"), config);
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(tempDir.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.hasNode("route:inherited-spring-boot-route"));
    }

    @Test
    void selectedApplicationRetainsEffectiveParentCamelAndSpringBootBoms(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>3.20.0</version>
                    <type>pom</type><scope>import</scope></dependency>
                  <dependency><groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-dependencies</artifactId><version>2.7.6</version>
                    <type>pom</type><scope>import</scope></dependency>
                </dependencies></dependencyManagement></project>
                """);
        Path app = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>spring-app</artifactId>
                  <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies>
                </project>
                """);
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="inherited-framework-boms-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        Properties config = new Properties();
        try (var input = Files.newInputStream(tempDir.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        assertEquals("app", config.getProperty("project.sourcePath"));
        assertEquals("org.apache.camel.springboot:camel-spring-boot-bom:3.20.0",
                config.getProperty("project.applicationBom"));
        assertEquals("3.20.0", config.getProperty("project.platformBomVersion"));
        assertEquals("2.7.6", config.getProperty("project.springBootVersion"));
        assertPomProvenanceIsSeparatorIndependent(tempDir);
    }

    /**
     * The ancestry lookup that reaches the inherited BOMs above rebuilds {@code app/pom.xml} from the selected source
     * path and matches it against the provenance the POM parser recorded. A parser that rendered the name with the
     * platform separator would stop the walk at the child on Windows and lose both inherited versions, so the discovery
     * graph must name every POM the way the rest of the graph does.
     */
    private static void assertPomProvenanceIsSeparatorIndependent(Path project) throws Exception {
        // The two inherited versions asserted above are themselves the behavioural check: the walk only reaches the
        // root POM's BOMs when the name it rebuilds for the child matches the provenance the parser recorded. This
        // pins the representation that makes those two sides agree.
        var reactor = new org.apache.camel.kit.graph.ProjectGraph();
        new org.apache.camel.kit.graph.parser.PomParser().parse(project, reactor);
        var pomFiles = reactor.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .map(node -> node.properties().get("file"))
                .filter(java.util.Objects::nonNull)
                .toList();
        assertTrue(pomFiles.contains("app/pom.xml"), pomFiles::toString);
        assertTrue(reactor.hasNode("maven-parent:app/pom.xml:example:platform"),
                () -> "The child's parent link must be keyed by the shared relative name: " + reactor.getNodes()
                        .keySet());
        for (var node : reactor.getNodes().values()) {
            String file = node.properties().get("file");
            assertFalse(file != null && file.contains("\\"),
                    () -> "POM provenance must not use a platform separator: " + node);
        }
    }

    @Test
    void anInheritedManagedVersionSelectsTheSamePackAsWritingItOnTheDependency(@TempDir Path tempDir)
            throws Exception {
        // The parent manages the dependency directly and the child imports a Camel BOM at another version. Maven
        // resolves the parent's, so the managed case must select whatever writing that version explicitly selects.
        assertManagedAndExplicitAgree(tempDir.resolve("camel-four"), "4.22.1", "3.20.0", null);
        assertManagedAndExplicitAgree(tempDir.resolve("camel-three"), "3.20.0", "4.22.1", "camel-upgrade");
    }

    /** Init a reactor twice — once with the version inherited, once written on the dependency — and compare. */
    private static void assertManagedAndExplicitAgree(
            Path project, String parentManagedVersion, String childBomVersion, String expectedPlatform)
            throws Exception {
        List<String> outcomes = new java.util.ArrayList<>();
        for (boolean explicit : List.of(false, true)) {
            Path reactor = project.resolve(explicit ? "explicit" : "managed");
            Files.createDirectories(reactor);
            Files.writeString(reactor.resolve("pom.xml"), """
                    <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                      <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                      <dependencyManagement><dependencies><dependency>
                        <groupId>org.apache.camel</groupId><artifactId>camel-core-engine</artifactId>
                        <version>PARENT_PLACEHOLDER</version>
                      </dependency></dependencies></dependencyManagement>
                    </project>
                    """.replace("PARENT_PLACEHOLDER", parentManagedVersion));
            Path app = Files.createDirectories(reactor.resolve("app"));
            Files.writeString(app.resolve("pom.xml"), """
                    <project><modelVersion>4.0.0</modelVersion>
                      <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                        <relativePath>../pom.xml</relativePath></parent><artifactId>application</artifactId>
                      <dependencyManagement><dependencies><dependency>
                        <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                        <version>CHILD_PLACEHOLDER</version><type>pom</type><scope>import</scope>
                      </dependency></dependencies></dependencyManagement>
                      <dependencies><dependency><groupId>org.apache.camel</groupId>
                        <artifactId>camel-core-engine</artifactId>VERSION_PLACEHOLDER</dependency></dependencies>
                    </project>
                    """.replace("CHILD_PLACEHOLDER", childBomVersion)
                    .replace("VERSION_PLACEHOLDER", explicit ? "<version>" + parentManagedVersion + "</version>" : ""));
            Path routes = Files.createDirectories(app.resolve("src/main/resources"));
            Files.writeString(routes.resolve("routes.xml"), """
                    <camelContext xmlns="http://camel.apache.org/schema/spring">
                      <route id="managed-core-route"><from uri="direct:start"/></route>
                    </camelContext>
                    """);

            CapturingPrinter printer = new CapturingPrinter();
            assertEquals(0, initCommand(reactor, printer).doCall(), printer.output());

            Properties config = new Properties();
            try (var input = Files.newInputStream(reactor.resolve(".camel-kit/config.properties"))) {
                config.load(input);
            }
            assertEquals(expectedPlatform, config.getProperty("project.sourcePlatform"), reactor::toString);
            outcomes.add(config.getProperty("project.sourcePlatform") + " / " + config.getProperty(
                    "project.camelVersion"));
        }
        assertEquals(outcomes.get(0), outcomes.get(1),
                "Inheriting the managed version must look the same to init as writing it on the dependency");
    }

    @Test
    void aPropertyChainSpanningTheModuleAndItsAncestorsResolvesTheFrameworkVersion(@TempDir Path tempDir)
            throws Exception {
        // The reference spans three levels: the BOM names boot.framework, which names boot.release, which the
        // application overrides. Neither the module's own properties nor the parent's can resolve this alone.
        assertInheritedFrameworkVersion(tempDir.resolve("child-override"),
                "<boot.release>2.7.6</boot.release>", "", "2.7.6");
        // The same chain, overridden by an intermediate parent while the application declares nothing of its own.
        assertInheritedFrameworkVersion(tempDir.resolve("intermediate-override"),
                "", "<boot.release>2.7.6</boot.release>", "2.7.6");
    }

    @Test
    void aFrameworkVersionBuiltFromAPropertyAndLiteralTextResolves(@TempDir Path tempDir) throws Exception {
        // The reference is only part of the value, so interpolating the whole value is not enough.
        assertInheritedFrameworkVersion(tempDir, "<boot.patch>6</boot.patch>", "", "2.7.6",
                "<boot.framework>2.7.${boot.patch}</boot.framework>");
    }

    private static void assertInheritedFrameworkVersion(
            Path project, String appProperties, String middleProperties, String expected)
            throws Exception {
        assertInheritedFrameworkVersion(project, appProperties, middleProperties, expected,
                "<boot.framework>${boot.release}</boot.framework>\n                  "
                                                                                            + "<boot.release>2.7.0</boot.release>");
    }

    /** A three-level reactor whose root defines the framework property chain that a lower level overrides. */
    private static void assertInheritedFrameworkVersion(
            Path project, String appProperties, String middleProperties, String expected, String rootProperties)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <properties>
                  ROOT_PROPERTIES_PLACEHOLDER
                </properties>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>3.20.0</version>
                    <type>pom</type><scope>import</scope></dependency>
                  <dependency><groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-dependencies</artifactId><version>${boot.framework}</version>
                    <type>pom</type><scope>import</scope></dependency>
                </dependencies></dependencyManagement></project>
                """.replace("ROOT_PROPERTIES_PLACEHOLDER", rootProperties));
        Path middle = Files.createDirectories(project.resolve("services"));
        Files.writeString(middle.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>services</artifactId>
                  <packaging>pom</packaging>
                  <properties>MIDDLE_PLACEHOLDER</properties>
                </project>
                """.replace("MIDDLE_PLACEHOLDER", middleProperties));
        Path app = Files.createDirectories(middle.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>services</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>spring-app</artifactId>
                  <properties>APP_PLACEHOLDER</properties>
                  <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies>
                </project>
                """.replace("APP_PLACEHOLDER", appProperties));
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="property-chain-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(project, printer).doCall(), printer.output());

        Properties config = new Properties();
        try (var input = Files.newInputStream(project.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        assertEquals("services/app", config.getProperty("project.sourcePath"), project::toString);
        assertEquals("3.20.0", config.getProperty("project.platformBomVersion"), project::toString);
        assertEquals(expected, config.getProperty("project.springBootVersion"), project::toString);
    }

    @Test
    void childPropertyOverridesTheVersionOfAnInheritedFrameworkBom(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <properties><boot.framework>2.7.0</boot.framework></properties>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>3.20.0</version>
                    <type>pom</type><scope>import</scope></dependency>
                  <dependency><groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-dependencies</artifactId><version>${boot.framework}</version>
                    <type>pom</type><scope>import</scope></dependency>
                </dependencies></dependencyManagement></project>
                """);
        Path app = Files.createDirectories(tempDir.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>spring-app</artifactId>
                  <properties><boot.framework>2.7.6</boot.framework></properties>
                  <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies>
                </project>
                """);
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="overridden-framework-property-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        Properties config = new Properties();
        try (var input = Files.newInputStream(tempDir.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        assertEquals("app", config.getProperty("project.sourcePath"));
        assertEquals("3.20.0", config.getProperty("project.platformBomVersion"));
        // Maven's effective POM for the child manages Spring Boot at the overridden property, not the parent's 2.7.0.
        assertEquals("2.7.6", config.getProperty("project.springBootVersion"));
    }

    @Test
    void initSelectsTheLegacyModuleWhenASiblingAlreadyRunsCamelFour(@TempDir Path tempDir) throws Exception {
        writeStarterModule(tempDir.resolve("orders"), "orders", "3.20.0");
        writeStarterModule(tempDir.resolve("billing"), "billing", "4.22.1");

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());

        Properties config = new Properties();
        try (var input = Files.newInputStream(tempDir.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        assertEquals("camel-upgrade", config.getProperty("project.sourcePlatform"));
        assertEquals("orders", config.getProperty("project.sourcePath"));
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(tempDir.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.hasNode("route:orders-route"));
        assertFalse(graph.hasNode("route:billing-route"),
                "Only the module being migrated belongs in the migration graph");
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                .map(node -> node.properties())
                .anyMatch(fields -> "camel-starter-version-evidence".equals(fields.get("kind"))
                        && "3.20.0".equals(fields.get("version"))));
        assertFalse(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                .map(node -> node.properties())
                .anyMatch(fields -> "4.22.1".equals(fields.get("version"))),
                "The sibling module's Camel 4 evidence must not reach the migration graph");
    }

    @Test
    void initRequiresOneModuleWhenSeveralLegacyStarterApplicationsAreDetected(@TempDir Path tempDir) throws Exception {
        writeStarterModule(tempDir.resolve("orders"), "orders", "3.20.0");
        writeStarterModule(tempDir.resolve("billing"), "billing", "3.20.0");

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(1, initCommand(tempDir, printer).doCall(), printer.output());
        assertTrue(printer.output().contains("Several camel-upgrade application modules"), printer.output());
        assertFalse(Files.exists(tempDir.resolve(".camel-kit")),
                "Ambiguous module selection must be resolved before init writes workspace files");
    }

    @Test
    void aLegacyModuleStaysSelectableWhenASiblingDependsOnIt(@TempDir Path tempDir) throws Exception {
        // "shipping" is scanned after "orders", so its dependency on orders is read once orders already has a
        // project node. Only that node carries the POM path, and dropping it loses the module as a migration
        // source. The group is written as an expression both ways a POM can name a sibling in the same reactor.
        int reactorIndex = 0;
        for (String siblingGroup : List.of("${company.group}", "${project.groupId}")) {
            Path reactor = tempDir.resolve("reactor" + reactorIndex++);
            writeStarterModule(reactor.resolve("orders"), "orders", "3.20.0");
            writeStarterModule(reactor.resolve("shipping"), "shipping", "4.22.1", siblingGroup);

            CapturingPrinter printer = new CapturingPrinter();
            assertEquals(0, initCommand(reactor, printer).doCall(), printer.output());

            Properties config = new Properties();
            try (var input = Files.newInputStream(reactor.resolve(".camel-kit/config.properties"))) {
                config.load(input);
            }
            assertEquals("camel-upgrade", config.getProperty("project.sourcePlatform"), siblingGroup);
            assertEquals("orders", config.getProperty("project.sourcePath"), siblingGroup);

            // The discovery the selection above reads must still know the module by its POM and its consumer.
            var discovery = new org.apache.camel.kit.graph.ProjectGraph();
            new org.apache.camel.kit.graph.parser.PomParser().parse(reactor, discovery);
            var orders = discovery.getNode("maven:example:orders");
            assertNotNull(orders, siblingGroup);
            assertEquals("orders/pom.xml", orders.properties().get("file"), siblingGroup);
            assertTrue(discovery.getEdges().stream()
                    .anyMatch(edge -> edge.from().equals("maven:example:shipping")
                            && edge.to().equals("maven:example:orders")),
                    () -> siblingGroup + " must keep the edge from the consuming module");
        }
    }

    @Test
    void aTestScopedDependencyOnASiblingIsStillATestSignal(@TempDir Path tempDir) throws Exception {
        // The sibling's artifact node describes the module, not how a consumer depends on it, so the only place
        // the scope can live is the edge. Nothing else in this reactor looks like a test.
        Path tested = writeAggregator(tempDir.resolve("test-scope"));
        writeStarterModule(tested.resolve("orders"), "orders", "4.22.1");
        writeStarterModule(tested.resolve("billing"), "billing", "4.22.1", "example", "test");

        Properties config = configAfterInit(tested);
        assertEquals("true", config.getProperty("project.hasTests"), "A test-scoped sibling is a baseline test");
        assertTrue(Files.isRegularFile(tested.resolve(".camel-kit/baseline-test-results.json")));

        // Control: the same reactor with the dependency at compile scope has no test signal at all.
        Path control = writeAggregator(tempDir.resolve("compile-scope"));
        writeStarterModule(control.resolve("orders"), "orders", "4.22.1");
        writeStarterModule(control.resolve("billing"), "billing", "4.22.1", "example", "compile");

        Properties controlConfig = configAfterInit(control);
        assertEquals("false", controlConfig.getProperty("project.hasTests"));
        assertFalse(Files.exists(control.resolve(".camel-kit/baseline-test-results.json")));
    }

    @Test
    void aSiblingManagedAtTestScopeIsStillATestSignal(@TempDir Path tempDir) throws Exception {
        // Maven takes the scope from the matching managed declaration when the dependency omits one, so the
        // saved edge must say test rather than fall through to the compile default.
        Path managed = writeAggregator(tempDir.resolve("managed-scope"));
        writeStarterModule(managed.resolve("orders"), "orders", "4.22.1");
        writeStarterModule(managed.resolve("billing"), "billing", "4.22.1", "example", null, "test");

        Properties config = configAfterInit(managed);
        assertEquals("true", config.getProperty("project.hasTests"), "A managed test scope is a baseline test");
        assertTrue(Files.isRegularFile(managed.resolve(".camel-kit/baseline-test-results.json")));

        var graph = org.apache.camel.kit.graph.GraphSerializer.read(managed.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.getEdges().stream()
                .anyMatch(edge -> edge.from().equals("maven:example:billing")
                        && edge.to().equals("maven:example:orders")
                        && "test".equals(edge.properties().get("scope"))),
                () -> "The saved edge must carry the managed scope: " + graph.getEdges());
    }

    @Test
    void aNestedMigrationModuleKeepsItsInheritedScopeAndWritesTheBaseline(@TempDir Path tempDir) throws Exception {
        // init selects the Camel 3 module, so the graph is scoped to it. Maven still resolves that module against
        // the reactor parent, which is where its test scope is declared, and the baseline files belong to the
        // workspace at the reactor root rather than to the module being scanned.
        Path reactor = writeScopeInheritingReactor(tempDir.resolve("inherited"), "<scope>test</scope>", "");

        Properties config = configAfterInit(reactor);
        assertEquals("camel-upgrade", config.getProperty("project.sourcePlatform"));
        assertEquals("reporting", config.getProperty("project.sourcePath"));
        assertEquals("true", config.getProperty("project.hasTests"));
        assertEquals("not_run", config.getProperty("project.baselineTestStatus"));

        Path workspace = reactor.resolve(".camel-kit");
        assertTrue(Files.isRegularFile(workspace.resolve("baseline-test-results.json")));
        assertTrue(Files.isRegularFile(workspace.resolve("baseline-routes.txt")));
        String inventory = Files.readString(workspace.resolve("baseline-tests.txt"));
        assertTrue(inventory.contains("BillingTest"), () -> "Inventory must cover the selected module: " + inventory);
        assertFalse(inventory.contains("OrdersTest"), () -> "A sibling's tests are not the baseline: " + inventory);

        assertEquals("test", scopeOnPersistedSiblingEdge(reactor),
                "The scoped graph must keep the scope the reactor parent declares");

        // The parent can hold the scope in a property, and the module must read it the same way.
        Path byProperty = writeScopeInheritingReactor(tempDir.resolve("by-property"),
                "<scope>${sibling.scope}</scope>", "<sibling.scope>test</sibling.scope>");
        configAfterInit(byProperty);
        assertEquals("test", scopeOnPersistedSiblingEdge(byProperty),
                "A parent-defined scope property must resolve for the selected module too");

        // Control: the same reactor with the parent declaring compile records compile, not a revived test scope.
        Path control = writeScopeInheritingReactor(tempDir.resolve("compile"), "<scope>compile</scope>", "");
        configAfterInit(control);
        assertEquals("compile", scopeOnPersistedSiblingEdge(control));
    }

    /** The scope on the saved edge from the selected module to its sibling "orders". */
    private static String scopeOnPersistedSiblingEdge(Path reactor) throws Exception {
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(
                reactor.resolve(".camel-kit/project-graph.json"));
        return graph.getEdges().stream()
                .filter(edge -> edge.to().equals("maven:example:orders"))
                .map(edge -> edge.properties().get("scope"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No sibling edge in " + graph.getEdges()));
    }

    @Test
    void inventoriesNameFilesAsTheWorkspaceReadsThemBack(@TempDir Path tempDir) throws Exception {
        // Validation resolves these entries against the workspace it runs in, not against the module the graph
        // was scoped to, so every entry has to exist when looked up from there.
        Path reactor = writeScopeInheritingReactor(tempDir.resolve("inventories"), "<scope>test</scope>", "");
        Path contracts = Files.createDirectories(reactor.resolve("reporting/src/main/resources/contracts"));
        Files.writeString(contracts.resolve("billing.xsd"),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>\n");

        Properties config = configAfterInit(reactor);
        assertEquals("reporting", config.getProperty("project.sourcePath"));

        for (String inventory : List.of("baseline-routes.txt", "baseline-contracts.txt")) {
            Path file = reactor.resolve(".camel-kit").resolve(inventory);
            assertTrue(Files.isRegularFile(file), inventory);
            List<String> entries = Files.readAllLines(file).stream().filter(line -> !line.isBlank()).toList();
            assertFalse(entries.isEmpty(), inventory);
            for (String entry : entries) {
                assertTrue(entry.startsWith("reporting/"),
                        () -> inventory + " must name the selected module: " + entry);
                assertTrue(Files.isRegularFile(reactor.resolve(entry)),
                        () -> inventory + " entry is not resolvable from the workspace: " + entry);
            }
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void anOptedInBaselineUsesTheReactorWrapperForTheSelectedModule(@TempDir Path tempDir) throws Exception {
        // The selected module has no wrapper of its own; the reactor that builds it does. Running that one with
        // the module selected is what a developer would do by hand, and the only way to get a baseline at all.
        Path reactor = writeScopeInheritingReactor(tempDir.resolve("wrapper"), "<scope>test</scope>", "");
        Path invocation = reactor.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(reactor, invocation, reactor.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(reactor, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertTrue(Files.isRegularFile(invocation), "The reactor wrapper must be the one that runs");
        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                "Must select the module and build what it depends on");

        // Validation re-runs the tests from the initialized workspace and builds [module:]class#method against it.
        // A baseline that names the same test differently reads there as a test that disappeared.
        var results = baselineResults(reactor);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"),
                () -> "The baseline must name tests as the workspace reads them back: " + results);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void propertyModuleBaselineUsesTheReactorOnceEvenWhenTestsFail(@TempDir Path tempDir) throws Exception {
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("property-module"), "<scope>test</scope>", "");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>")
                        .replace("<properties>", "<properties><app.dir>reporting</app.dir>"));
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);
        Path wrapper = workspace.resolve("mvnw");
        Files.writeString(wrapper, Files.readString(wrapper)
                .replace("name=\"billingBaseline\"/>", "name=\"billingBaseline\"><failure/></testcase>")
                .replace("exit 0", "exit 1"));

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());
        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation));
        assertEquals("failed", baselineResults(workspace).path("tests")
                .path("reporting:example.BillingTest#billingBaseline").path("status").asText());
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void theLastDefaultProfileToSetTheModulePathDecidesMembership(@TempDir Path tempDir) throws Exception {
        // Two default-active profiles set app.dir in turn. Maven applies them in declaration order, so the
        // reactor it builds is the one the later profile names; reading them the other way round would send a
        // genuine reactor member off to a standalone build of its own POM.
        for (boolean selectedLast : List.of(true, false)) {
            Path workspace = writeProfileOrderedModuleReactor(
                    tempDir.resolve("ordered-" + selectedLast), selectedLast);
            Path invocation = workspace.resolve("mvnw-invocation.txt");
            writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"),
                    false);

            CapturingPrinter printer = new CapturingPrinter();
            InitCommand command = initCommand(workspace, printer);
            command.recordBaseline = true;
            assertEquals(0, command.doCall(), printer.output());

            assertEquals(List.of(selectedLast
                    ? reactorInvocation("reporting")
                    : standaloneInvocation("reporting")),
                    wrapperInvocations(invocation),
                    "the later profile names " + (selectedLast ? "the selected module" : "another module"));
        }
    }

    /**
     * The reactor of {@link #writeScopeInheritingReactor}, with its application module named through {@code ${app.dir}}
     * and two default-active profiles setting that property — the second one naming the selected module, or some other
     * directory.
     */
    private static Path writeProfileOrderedModuleReactor(Path reactor, boolean selectedLast) throws Exception {
        writeScopeInheritingReactor(reactor, "<scope>test</scope>", "");
        Path pom = reactor.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom)
                .replace("<module>reporting</module>", "<module>${app.dir}</module>")
                .replace("</project>", """
                        <profiles>
                          <profile><id>first</id>
                            <activation><activeByDefault>true</activeByDefault></activation>
                            <properties><app.dir>FIRST_PLACEHOLDER</app.dir></properties></profile>
                          <profile><id>second</id>
                            <activation><activeByDefault>true</activeByDefault></activation>
                            <properties><app.dir>SECOND_PLACEHOLDER</app.dir></properties></profile>
                        </profiles></project>
                        """
                        .replace("FIRST_PLACEHOLDER", selectedLast ? "other-app" : "reporting")
                        .replace("SECOND_PLACEHOLDER", selectedLast ? "reporting" : "other-app")));
        return reactor;
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aModulePathTheProjectOverridesInMavenConfigDecidesMembership(@TempDir Path tempDir) throws Exception {
        // The POM defaults app.dir to a directory that is not the selected module, and the project's own
        // .mvn/maven.config overrides it. Maven reads that file on every wrapper invocation, so the reactor the
        // wrapper builds does contain the module, and -pl also builds the unpublished sibling it depends on.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("configured"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                "-Dapp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                "the configured override names the selected module");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aCommentInMavenConfigIsNotAnOverride(@TempDir Path tempDir) throws Exception {
        // Maven reads maven.config one argument per line and ignores a line beginning with '#'. An example
        // written inside a comment is documentation, not a definition, and the POM's own value still stands.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("commented"), "<scope>test</scope>",
                "<app.dir>reporting</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                "# Use -Dapp.dir=other-app to select the alternate application\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                "a commented-out example must not select another module");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aConfiguredModulePathKeepsTheSpacesInsideIt(@TempDir Path tempDir) throws Exception {
        // One argument per line, taken verbatim: the value runs to the end of the line, so a directory whose
        // name contains a space is named in full. Cutting it at the first space would miss the module entirely.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("spaced"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Files.move(workspace.resolve("reporting"), workspace.resolve("reporting team"));
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                "-Dapp.dir=reporting team\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting team/target/surefire-reports"),
                false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting team")), wrapperInvocations(invocation),
                "the module path must keep the space the project gave it");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting team:example.BillingTest#billingBaseline"),
                results::toString);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-D", "--define"})
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aDefinitionOnTheLineBelowItsOptionIsStillAnOverride(String option, @TempDir Path tempDir) throws Exception {
        // Maven's -D and --define take a separate value, and one argument per line lets a project write the
        // option and its definition on consecutive lines. Maven applies that override, so membership has to see
        // it too; reading each line in isolation would leave the module looking like a non-member.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("separated"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                option + "\napp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                option + " with its definition on the next line must select the module Maven selects");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @ParameterizedTest
    @ValueSource(strings = {"app.dir=reporting team", "\"app.dir=reporting team\"", "app.dir =reporting team"})
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aSeparateDefinitionIsReadTheWayMavenReadsIt(String definition, @TempDir Path tempDir) throws Exception {
        // Maven drops the double quotes a project wraps a definition in and trims the property name, but keeps the
        // value exactly as written. Taking the line literally would leave a quote in the name or look up "app.dir "
        // and find no override at all, and trimming the value would lose the space the directory name contains.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("separate"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Files.move(workspace.resolve("reporting"), workspace.resolve("reporting team"));
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                "--define\n" + definition + "\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting team/target/surefire-reports"),
                false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting team")), wrapperInvocations(invocation),
                () -> "Maven applies the definition " + definition + ", so membership must see it too");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting team:example.BillingTest#billingBaseline"),
                results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aCommentIsNotEndedByAUnicodeLineSeparator(@TempDir Path tempDir) throws Exception {
        // Maven ends an entry at a carriage return or a newline, so U+2028 inside a comment is a character in the
        // comment. Splitting on every Unicode line break would end the comment there and read the rest of the
        // sentence as a real override, which is the very mistake the comment was written to describe.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("separator"), "<scope>test</scope>",
                "<app.dir>reporting</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                // (char) 0x2028 is U+2028 LINE SEPARATOR, named rather than embedded so it stays visible.
                "# Use" + (char) 0x2028 + "-Dapp.dir=other-app to select the alternate application\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                "a line separator inside a comment does not start a new argument");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @ParameterizedTest
    @CsvSource({
            // The archive name carries the version, so a directory naming another one does not change the reading,
            // and a mirror that renamed the archive names no version at all.
            "3.6.3,  reactor,    https://repo.maven.apache.org/.../apache-maven/3.6.3/apache-maven-3.6.3-bin.zip, none",
            "3.9.9,  standalone, https://repo.maven.apache.org/.../apache-maven/3.9.9/apache-maven-3.9.9-bin.zip, none",
            "3.6.3,  reactor,    https://mirror.example.com/apache-maven-3.10-mirror/apache-maven-3.6.3-bin.zip, none",
            // The archive name says nothing and the two readings disagree, so only the wrapper can settle it.
            "unnamed,reactor,    https://mirror.example.com/apache-maven-3.6.3/maven-bin.zip,                    3.6.3"
    })
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void mavenConfigIsReadTheWayTheProjectsOwnWrapperReadsIt(
            String wrapperVersion, String selection, String distributionUrl, String reportedVersion,
            @TempDir Path tempDir)
            throws Exception {
        // One argument per line arrived in Maven 3.9.0. A project pinned to an older wrapper can put two options
        // on one line, and that wrapper splits them on whitespace and applies the override — so the reactor is
        // what it builds. Reading its file the modern way would take the whole line as one unknown argument,
        // drop the override, and cost that project the sibling its test needs.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("wrapper"),
                "<scope>test</scope>", "<app.dir>other-app</app.dir>");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        declareWrapperDistribution(workspace, distributionUrl);
        Files.writeString(workspace.resolve(".mvn/maven.config"), "-B -Dapp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false,
                "none".equals(reportedVersion) ? null : "Apache Maven " + reportedVersion + " (deadbeef)");

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of("reactor".equals(selection)
                ? reactorInvocation("reporting")
                : standaloneInvocation("reporting")),
                wrapperInvocations(invocation),
                () -> "a " + wrapperVersion + " wrapper decides whether that line holds one argument or two");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void quotesAroundAWholeOptionAreNotPartOfIt(@TempDir Path tempDir) throws Exception {
        // Maven removes a pair of double quotes wrapping a whole argument before it decides what the argument is,
        // so "-Dapp.dir=reporting team" is the same override as -Dapp.dir=reporting team. Looking for -D at the
        // very start would see the quote instead, read no override, and leave the module out of the reactor.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("quoted-option"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Files.move(workspace.resolve("reporting"), workspace.resolve("reporting team"));
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(workspace.resolve(".mvn/maven.config"), "\"-Dapp.dir=reporting team\"\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting team/target/surefire-reports"),
                false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting team")), wrapperInvocations(invocation),
                "the quotes wrap the option, and the space inside the value is still part of it");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting team:example.BillingTest#billingBaseline"),
                results::toString);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3.9.1", "3.9.3"})
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aCommentLineIsOnlyACommentFromThreeNineThree(String wrapperVersion, @TempDir Path tempDir) throws Exception {
        // One argument per line arrived in 3.9.0, but a line beginning with # only became a comment in 3.9.3.
        // Between them Maven hands that line to the option parser like any other, so a preceding --define consumes
        // it and the next line stays a real override. Treating # as a comment for 3.9.1 would instead feed the
        // override itself to --define, lose it, and cost the project the reactor.
        boolean commentsSupported = "3.9.3".equals(wrapperVersion);
        // 3.9.3 removes the #flag line, leaving --define immediately before another option, which Maven rejects
        // with "Missing argument for option: D" without running anything. So that version gets a file it can
        // parse: the comment is ignored and the override below it stands. On 3.9.1 all three lines are arguments,
        // --define consumes #flag, and the override below it stands for a different reason.
        String configuration = commentsSupported
                ? "# Example: --define app.dir=other-app\n-Dapp.dir=reporting\n"
                : "--define\n#flag\n-Dapp.dir=reporting\n";
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("comments"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, wrapperVersion);
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(workspace.resolve(".mvn/maven.config"), configuration);
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                () -> "on " + wrapperVersion + " this file overrides app.dir, so the reactor builds the module");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aConfigurationMavenRefusesRecordsNoBaseline(@TempDir Path tempDir) throws Exception {
        // Whether --define before another option is a definition is Maven's judgement, not Kit's: a leading dash
        // cannot tell the valid name -my.property from the option -X. Maven refuses this file on every
        // invocation, so no test runs whichever command Kit picks, and the baseline says so rather than
        // guessing. Pre-empting the refusal here would only risk discarding an override Maven does apply.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("refused-config"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(workspace.resolve(".mvn/maven.config"),
                "--define\n-X\n-Dapp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        // Maven rejects the configuration on every invocation, so no test ever runs, whichever command Kit picks.
        Files.writeString(workspace.resolve("mvnw"), """
                #!/bin/sh
                { echo 'INVOCATION_MARKER'; printf '%s\\n' "$@"; } >> 'INVOCATION_PLACEHOLDER'
                echo '[ERROR] Missing argument for option: D' >&2
                exit 1
                """
                .replace("INVOCATION_MARKER", INVOCATION_MARKER)
                .replace("INVOCATION_PLACEHOLDER", invocation.toString()));
        workspace.resolve("mvnw").toFile().setExecutable(true);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        List<List<String>> attempts = wrapperInvocations(invocation);
        assertEquals(1, attempts.size(),
                () -> "Maven refuses the file, so there is nothing to retry: " + attempts);
        var results = baselineResults(workspace);
        assertEquals("not_run", results.get("status").asText(), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void cancellingInitStopsTheVersionProbeBeforeAnyTestBuild(@TempDir Path tempDir) throws Exception {
        // The TUI cancels with Future.cancel(true). Catching the interrupt as "no version" would carry on and
        // start a test build the caller no longer wants, leaving the probe running behind it. The probe has to
        // die with the request, and nothing may be launched after it.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("cancelled"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        declareWrapperDistribution(workspace, "https://mirror.example.com/maven/maven-bin.zip");
        Files.writeString(workspace.resolve(".mvn/maven.config"), "-B -Dapp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        Path probePid = workspace.resolve("version-probe.pid");
        // --version blocks until it is killed, which is how a wrapper downloading its distribution behaves.
        // The pid is published by rename: a reader that waits only for the file to exist would otherwise be
        // able to open it after the shell created it and before the echo had written anything into it.
        Files.writeString(workspace.resolve("mvnw"), """
                #!/bin/sh
                case "$1" in
                    --version)
                        echo $$ > 'PID_PLACEHOLDER.tmp'
                        mv 'PID_PLACEHOLDER.tmp' 'PID_PLACEHOLDER'
                        sleep 120
                        exit 0
                        ;;
                esac
                { echo 'INVOCATION_MARKER'; printf '%s\\n' "$@"; } >> 'INVOCATION_PLACEHOLDER'
                exit 0
                """
                .replace("PID_PLACEHOLDER", probePid.toString())
                .replace("INVOCATION_MARKER", INVOCATION_MARKER)
                .replace("INVOCATION_PLACEHOLDER", invocation.toString()));
        workspace.resolve("mvnw").toFile().setExecutable(true);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        // Read on the worker itself, before anything else can interrupt that thread again.
        var interruptedOnReturn = new java.util.concurrent.atomic.AtomicBoolean();
        var returned = new java.util.concurrent.CountDownLatch(1);
        try {
            var running = executor.submit((java.util.concurrent.Callable<Integer>) () -> {
                try {
                    return command.doCall();
                } finally {
                    interruptedOnReturn.set(Thread.currentThread().isInterrupted());
                    returned.countDown();
                }
            });
            long probeDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
            while (!Files.isRegularFile(probePid) && System.nanoTime() < probeDeadline) {
                Thread.onSpinWait();
            }
            assertTrue(Files.isRegularFile(probePid), "the wrapper never reached --version");
            long pid = Long.parseLong(Files.readString(probePid).trim());
            running.cancel(true);

            long exitDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
            while (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)
                    && System.nanoTime() < exitDeadline) {
                Thread.onSpinWait();
            }
            assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false),
                    "the version probe outlived the cancelled request");

            // Wait for the worker to actually return before judging what it launched. Checking straight after
            // the probe dies would pass whether or not the cancellation was honoured. The latch, not
            // shutdownNow, is what waits here: interrupting the thread again would forge the flag below.
            assertTrue(returned.await(60, java.util.concurrent.TimeUnit.SECONDS),
                    "the cancelled init worker never returned");
            assertFalse(Files.exists(invocation),
                    () -> "a cancelled init must not start a test build: " + invocation);
            assertTrue(interruptedOnReturn.get(),
                    "the worker returned with its interrupt cleared, so the caller cannot tell it was cancelled");
            var results = baselineResults(workspace);
            assertEquals("not_run", results.get("status").asText(), results::toString);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aPropertyNameMayBeginWithADash(@TempDir Path tempDir) throws Exception {
        // Maven takes -my.property=true as the definition --define was waiting for, and applies the override on
        // the line after it. Refusing every dash-prefixed definition would discard that override and send a
        // sibling-dependent test off to build its own POM alone.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("dashed-name"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        declareWrapper(workspace, "3.10.2");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        Files.writeString(workspace.resolve(".mvn/maven.config"),
                "--define\n-my.property=true\n-Dapp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                "a dash-prefixed property name is a definition, and the override below it still applies");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aQuietWrapperStillReportsItsVersion(@TempDir Path tempDir) throws Exception {
        // A project whose maven.config carries -q gets a bare number from its own --version, with no banner. That
        // is still the answer: this one is 3.8.8, which splits the line on whitespace and applies the override,
        // so the reactor builds the unpublished sibling the test needs. Reading only the banner would miss it.
        Path workspace = writeScopeInheritingReactor(tempDir.resolve("quiet"), "<scope>test</scope>",
                "<app.dir>other-app</app.dir>");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom,
                Files.readString(pom).replace("<module>reporting</module>", "<module>${app.dir}</module>"));
        declareWrapperDistribution(workspace, "https://mirror.example.com/maven/maven-bin.zip");
        Files.writeString(workspace.resolve(".mvn/maven.config"), "-q -Dapp.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), false,
                "3.8.8");

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(reactorInvocation("reporting")), wrapperInvocations(invocation),
                "a quiet wrapper answers with the version alone, and it is still 3.8.8");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aRenamedModernWrapperStillKeepsAnIndependentApplicationOnItsOwnPom(@TempDir Path tempDir) throws Exception {
        // A mirror renamed the archive, so the two readings disagree: read as whitespace, the example inside the
        // comment becomes a real override and the application looks like a reactor module. Selecting it would send
        // Maven into the module that is not checked out, where it stops before it can report an unknown selector,
        // so the standalone retry never runs and a passing test is recorded as not_run. The wrapper itself settles
        // it — asking costs one --version, which reads no reactor and works in this partial checkout.
        Path workspace = writeApplicationBesideReactor(tempDir.resolve("renamed-modern"));
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom)
                .replace("<module>orders</module>", "<module>${app.dir}</module><module>archive</module>")
                .replace("<dependencyManagement>",
                        "<properties><app.dir>orders</app.dir></properties><dependencyManagement>"));
        declareWrapperDistribution(workspace, "https://mirror.example.com/maven/maven-bin.zip");
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn")).resolve("maven.config"),
                "# Example: --define app.dir=reporting\n");
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), true,
                "Apache Maven 3.9.3 (deadbeef)");

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(standaloneInvocation("reporting")), wrapperInvocations(invocation),
                "the wrapper reports 3.9.3, so the example stays a comment and the application keeps its own POM");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aKnownNonMemberKeepsItsOwnPomWhenAnotherModuleIsAProperty(@TempDir Path tempDir) throws Exception {
        // The outer POM names an unrelated module through a property, and lists one that is not checked out.
        // Resolving the property shows the selected application is in no reactor here, so it is built directly:
        // -pl would send Maven into the missing module and stop it before it ever reached the selector.
        Path workspace = writeApplicationBesideReactor(tempDir.resolve("partial"));
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom)
                .replace("<module>orders</module>", "<module>${library.dir}</module><module>archive</module>")
                .replace("<dependencyManagement>",
                        "<properties><library.dir>orders</library.dir></properties><dependencyManagement>"));
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), true);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        assertEquals(List.of(standaloneInvocation("reporting")), wrapperInvocations(invocation),
                "a known non-member is built from its own POM, once");
        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void baselineUsesTheReactorWhenTheModuleProfileIsActive(@TempDir Path tempDir) throws Exception {
        for (boolean active : List.of(true, false)) {
            Path workspace = writeApplicationBesideReactor(tempDir.resolve("profile-" + active));
            Path pom = workspace.resolve("pom.xml");
            Files.writeString(pom, Files.readString(pom).replace("</project>", String.format(Locale.ROOT, """
                    <profiles><profile><id>reporting-app</id>
                      <activation><activeByDefault>%s</activeByDefault></activation>
                      <modules><module>reporting</module></modules>
                    </profile></profiles></project>
                    """, active)));
            Path invocation = workspace.resolve("mvnw-invocation.txt");
            writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"),
                    !active);

            CapturingPrinter printer = new CapturingPrinter();
            InitCommand command = initCommand(workspace, printer);
            command.recordBaseline = true;
            assertEquals(0, command.doCall(), printer.output());

            List<List<String>> commands = wrapperInvocations(invocation);
            assertEquals(active ? 1 : 2, commands.size(), commands::toString);
            assertEquals(reactorInvocation("reporting"), commands.getFirst(), commands::toString);
            if (!active) {
                assertEquals(standaloneInvocation("reporting"), commands.getLast(), commands::toString);
            }
            var results = baselineResults(workspace);
            assertEquals("passed", results.path("status").asText(), results::toString);
            assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
        }
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void anIndependentProjectBesideTheReactorIsBuiltFromItsOwnPom(@TempDir Path tempDir) throws Exception {
        // -pl names a project in the reactor the wrapper builds. An application that merely sits beside those
        // modules is not one, and Maven rejects the invocation before a single test runs.
        Path workspace = writeApplicationBesideReactor(tempDir.resolve("standalone"));
        Path invocation = workspace.resolve("mvnw-invocation.txt");
        writeRecordingWrapper(workspace, invocation, workspace.resolve("reporting/target/surefire-reports"), true);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(workspace, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        List<List<String>> arguments = wrapperInvocations(invocation);
        assertFalse(arguments.stream().anyMatch(a -> a.contains("-pl")),
                () -> "The module is not in the reactor: " + arguments);
        assertEquals(standaloneInvocation("reporting"), arguments.getLast(),
                () -> "An independent project is built from its own POM: " + arguments);

        var results = baselineResults(workspace);
        assertEquals("passed", results.get("status").asText(), results::toString);
        assertTrue(results.path("tests").has("reporting:example.BillingTest#billingBaseline"), results::toString);
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void aBaselineRunThatProducedNoReportsLeavesTheEvidenceUnavailable(@TempDir Path tempDir) throws Exception {
        // Maven failing before Surefire says nothing about the project's own tests. Recording "failed" would claim
        // a failing baseline that was never observed; validation has to be told to establish it itself.
        Path reactor = writeScopeInheritingReactor(tempDir.resolve("refused"), "<scope>test</scope>", "");
        Files.writeString(reactor.resolve("mvnw"), "#!/bin/sh\necho 'build error' >&2\nexit 1\n");
        reactor.resolve("mvnw").toFile().setExecutable(true);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(reactor, printer);
        command.recordBaseline = true;
        assertEquals(0, command.doCall(), printer.output());

        var results = baselineResults(reactor);
        assertEquals("not_run", results.get("status").asText(), results::toString);
        assertEquals(0, results.get("testCount").asInt(), results::toString);

        Properties config = new Properties();
        try (var input = Files.newInputStream(reactor.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        assertEquals("not_run", config.getProperty("project.baselineTestStatus"));
    }

    private static com.fasterxml.jackson.databind.JsonNode baselineResults(Path workspace) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(workspace.resolve(".camel-kit/baseline-test-results.json").toFile());
    }

    /**
     * A stand-in Maven wrapper that records its arguments and writes one Surefire report for the selected module. When
     * rejectProjectSelection is set it refuses a {@code -pl} invocation the way Maven refuses a project that is not in
     * the reactor: a non-zero exit, before any report exists.
     */
    private static void writeRecordingWrapper(
            Path wrapperDir, Path invocation, Path reports, boolean rejectProjectSelection)
            throws Exception {
        writeRecordingWrapper(wrapperDir, invocation, reports, rejectProjectSelection, null);
    }

    /**
     * As above, and able to answer {@code --version} with exactly the line given — the full banner, or the bare number
     * a quiet Maven prints. That is the only way to learn which Maven a renamed distribution actually is; a null answer
     * is a wrapper that cannot say. The answer is not recorded as an invocation, because asking is not running a build.
     */
    private static void writeRecordingWrapper(
            Path wrapperDir, Path invocation, Path reports, boolean rejectProjectSelection, String versionAnswer)
            throws Exception {
        Files.writeString(wrapperDir.resolve("mvnw"), """
                #!/bin/sh
                case "$1" in --version|-v) VERSION_PLACEHOLDER ;; esac
                { echo 'INVOCATION_MARKER'; printf '%s\\n' "$@"; } >> 'INVOCATION_PLACEHOLDER'
                REJECT_PLACEHOLDER
                mkdir -p 'REPORTS_PLACEHOLDER'
                cat > 'REPORTS_PLACEHOLDER/TEST-example.BillingTest.xml' <<'XML'
                <testsuite name="example.BillingTest" tests="1">
                  <testcase classname="example.BillingTest" name="billingBaseline"/>
                </testsuite>
                XML
                exit 0
                """
                .replace("VERSION_PLACEHOLDER", versionAnswer == null
                        ? "exit 1"
                        : "echo '" + versionAnswer + "'; exit 0")
                .replace("INVOCATION_MARKER", INVOCATION_MARKER)
                .replace("INVOCATION_PLACEHOLDER", invocation.toString())
                .replace("REPORTS_PLACEHOLDER", reports.toString())
                .replace("REJECT_PLACEHOLDER", rejectProjectSelection
                        ? "case \"$*\" in *-pl*) "
                          + "echo '[ERROR] Could not find the selected project in the reactor: reporting -> [Help 1]' >&2; "
                          + "exit 1 ;; esac"
                        : ""));
        wrapperDir.resolve("mvnw").toFile().setExecutable(true);
    }

    /** Pins the Maven a project builds with, the way a wrapper declares it: the archive name carries the version. */
    private static void declareWrapper(Path workspace, String version) throws Exception {
        declareWrapperDistribution(workspace, String.format(Locale.ROOT,
                "https\\://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%1$s/apache-maven-%1$s-bin.zip",
                version));
    }

    /** Pins the exact distribution URL, for the mirrors and rewritten archive names a project may really use. */
    private static void declareWrapperDistribution(Path workspace, String url) throws Exception {
        Files.writeString(Files.createDirectories(workspace.resolve(".mvn/wrapper"))
                .resolve("maven-wrapper.properties"), "distributionUrl=" + url + "\n");
    }

    /** Starts each recorded invocation. No Maven argument looks like this, so it cannot be mistaken for one. */
    private static final String INVOCATION_MARKER = "=== invocation ===";

    /** Selecting a module in the reactor the wrapper builds. The module path is one argument, spaces and all. */
    private static List<String> reactorInvocation(String module) {
        return List.of("test", "-B", "-q", "-pl", module, "-am");
    }

    /** Building a module's own POM, which is what Kit falls back to when the module is in no reactor. */
    private static List<String> standaloneInvocation(String module) {
        return List.of("-f", module + "/pom.xml", "test", "-B", "-q");
    }

    /**
     * The argument lists the recording wrapper was given, one entry per argument. Joining them would read the same
     * whether the module path {@code reporting team} arrived as one argument or as two, which is the difference between
     * the reactor building the module and Maven never finding it.
     */
    private static List<List<String>> wrapperInvocations(Path invocation) throws Exception {
        List<List<String>> invocations = new ArrayList<>();
        for (String line : Files.readAllLines(invocation)) {
            if (line.equals(INVOCATION_MARKER)) {
                invocations.add(new ArrayList<>());
            } else {
                assertFalse(invocations.isEmpty(), () -> "an argument recorded before any invocation: " + line);
                invocations.getLast().add(line);
            }
        }
        return invocations;
    }

    /**
     * A workspace whose root reactor builds only "orders", with the Camel 3 "reporting" application beside it: the root
     * wrapper builds it, but it is in no {@code <modules>} list and inherits nothing.
     */
    private static Path writeApplicationBesideReactor(Path workspace) throws Exception {
        Files.createDirectories(workspace);
        Files.writeString(workspace.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <modules><module>orders</module></modules>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>4.22.1</version>
                    <type>pom</type><scope>import</scope></dependency>
                </dependencies></dependencyManagement></project>
                """);
        writeInheritingModule(workspace.resolve("orders"), "orders", "4.22.1", false);
        writeInheritingModule(workspace.resolve("reporting"), "reporting", "3.20.0", false, false, false);
        return workspace;
    }

    @Test
    void aSelectedModuleStillSeesTheBomItImportsFromASibling(@TempDir Path tempDir) throws Exception {
        // The BOM is neither the module nor one of its ancestors, so a scan of the module alone cannot find it.
        // Maven resolves the module against the whole reactor, and init and regeneration must agree with that.
        // Aggregation alone is enough: a reactor builds a module it lists in <modules> whether or not that module
        // inherits from it, so dropping the <parent> declaration must not cost the module its resolution context.
        for (boolean inherits : List.of(true, false)) {
            String shape = inherits ? "inheriting the reactor parent" : "aggregated without inheritance";
            Path reactor = writeBomImportingReactor(tempDir.resolve("imported-" + inherits), inherits, "test");

            Properties config = configAfterInit(reactor);
            assertEquals("reporting", config.getProperty("project.sourcePath"), shape);
            assertEquals("test", scopeOnPersistedSiblingEdge(reactor), "init must honour the sibling BOM: " + shape);
            assertEquals("true", config.getProperty("project.hasTests"), shape);

            // Regenerating the saved scope must not disagree with what init recorded.
            regenerateSavedGraph(reactor);
            assertEquals("test", scopeOnPersistedSiblingEdge(reactor),
                    "graph generate must honour it too: " + shape);

            // Control: the same reactor with the BOM declaring compile keeps compile through both commands.
            Path control = writeBomImportingReactor(tempDir.resolve("compile-" + inherits), inherits, "compile");
            configAfterInit(control);
            assertEquals("compile", scopeOnPersistedSiblingEdge(control), shape);
        }
    }

    @Test
    void scopedGraphResolvesSiblingBomOnlyForReactorMembers(@TempDir Path tempDir) throws Exception {
        for (boolean member : List.of(true, false)) {
            Path reactor = writeBomImportingReactor(tempDir.resolve("member-" + member), false, "test");
            Files.delete(reactor.resolve("reporting/src/test/java/example/BillingTest.java"));
            Path pom = reactor.resolve("pom.xml");
            Files.writeString(pom, Files.readString(pom)
                    .replace("<module>bom</module>", "<module>${bom.dir}</module>")
                    .replace("<module>reporting</module>", member ? "<module>${app.dir}</module>" : "")
                    .replace("<properties>", "<properties><bom.dir>bom</bom.dir><app.dir>reporting</app.dir>"));

            Properties config = configAfterInit(reactor);
            assertEquals("reporting", config.getProperty("project.sourcePath"));
            String expectedScope = member ? "test" : "compile";
            assertEquals(expectedScope, scopeOnPersistedSiblingEdge(reactor));
            assertEquals(Boolean.toString(member), config.getProperty("project.hasTests"));
            regenerateSavedGraph(reactor);
            assertEquals(expectedScope, scopeOnPersistedSiblingEdge(reactor));
        }
    }

    @Test
    void aNonMemberStillInheritsItsDeclaredParentsManagement(@TempDir Path tempDir) throws Exception {
        Path reactor = writeScopeInheritingReactor(tempDir.resolve("parent-only"), "<scope>test</scope>", "");
        Path pom = reactor.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom).replace("<module>reporting</module>", ""));
        Files.delete(reactor.resolve("reporting/src/test/java/example/BillingTest.java"));

        assertEquals("true", configAfterInit(reactor).getProperty("project.hasTests"));
        assertEquals("test", scopeOnPersistedSiblingEdge(reactor));
        regenerateSavedGraph(reactor);
        assertEquals("test", scopeOnPersistedSiblingEdge(reactor));
    }

    @Test
    void scopedGraphUsesBomFromDefaultProfileModules(@TempDir Path tempDir) throws Exception {
        for (boolean activeByDefault : List.of(true, false)) {
            Path reactor = writeBomImportingReactor(tempDir.resolve("profile-" + activeByDefault), false, "test");
            // Make the dependency scope the only test evidence in reporting.
            Files.delete(reactor.resolve("reporting/src/test/java/example/BillingTest.java"));
            Path pom = reactor.resolve("pom.xml");
            Files.writeString(pom, Files.readString(pom).replace("<module>bom</module>", "")
                    .replace("</project>", String.format(Locale.ROOT, """
                            <profiles><profile><id>local-bom</id>
                              <activation><activeByDefault>%s</activeByDefault></activation>
                              <modules><module>bom</module></modules>
                            </profile></profiles></project>
                            """, activeByDefault)));

            Properties config = configAfterInit(reactor);
            assertEquals("reporting", config.getProperty("project.sourcePath"));
            String expectedScope = activeByDefault ? "test" : "compile";
            assertEquals(expectedScope, scopeOnPersistedSiblingEdge(reactor));
            assertEquals(Boolean.toString(activeByDefault), config.getProperty("project.hasTests"));
            regenerateSavedGraph(reactor);
            assertEquals(expectedScope, scopeOnPersistedSiblingEdge(reactor));
        }
    }

    private static void regenerateSavedGraph(Path reactor) throws Exception {
        StringWriter err = new StringWriter();
        CommandRunner regenerate = new CommandRunner(
                new org.apache.camel.kit.command.graph.GraphGenerateCommand());
        regenerate.setErr(new PrintWriter(err));
        assertEquals(0, regenerate.execute("--project-dir", reactor.toString(),
                "-o", reactor.resolve(".camel-kit/project-graph.json").toString()), err.toString());
    }

    /**
     * A reactor whose "reporting" module takes the scope of its sibling dependency from the BOM module the reactor also
     * builds, either inheriting the reactor parent or only being aggregated by it.
     */
    private static Path writeBomImportingReactor(Path reactor, boolean inherits, String bomScope) throws Exception {
        writeScopeInheritingReactor(reactor, null, "", inherits);
        Files.writeString(Files.createDirectories(reactor.resolve("bom")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent>
                  <artifactId>scope-rules</artifactId><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId><version>1</version><scope>SCOPE_PLACEHOLDER</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """.replace("SCOPE_PLACEHOLDER", bomScope));
        return reactor;
    }

    /**
     * A reactor whose Camel 3 "reporting" module depends on the sibling "orders" with no scope of its own, the scope
     * being managed by the reactor parent, or — when managedScope is null — by a BOM the module imports instead.
     */
    private static Path writeScopeInheritingReactor(Path reactor, String managedScope, String parentProperties)
            throws Exception {
        return writeScopeInheritingReactor(reactor, managedScope, parentProperties, true);
    }

    /**
     * As above; when moduleInheritsParent is false the selected module declares its own coordinates and no
     * {@code <parent>}, so the reactor only aggregates it. Maven still builds it as part of the reactor.
     */
    private static Path writeScopeInheritingReactor(
            Path reactor, String managedScope, String parentProperties, boolean moduleInheritsParent)
            throws Exception {
        Files.createDirectories(reactor);
        Files.writeString(reactor.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <modules><module>bom</module><module>orders</module><module>reporting</module></modules>
                <properties>PROPERTIES_PLACEHOLDER</properties>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>4.22.1</version>
                    <type>pom</type><scope>import</scope></dependency>
                  MANAGED_PLACEHOLDER
                </dependencies></dependencyManagement></project>
                """.replace("PROPERTIES_PLACEHOLDER", parentProperties)
                .replace("MANAGED_PLACEHOLDER", managedScope == null
                        ? ""
                        : "<dependency><groupId>example</groupId><artifactId>orders</artifactId>"
                          + "<version>1</version>" + managedScope + "</dependency>"));
        writeInheritingModule(reactor.resolve("orders"), "orders", "4.22.1", false);
        writeInheritingModule(reactor.resolve("reporting"), "reporting", "3.20.0", true, managedScope == null,
                moduleInheritsParent);
        return reactor;
    }

    private static void writeInheritingModule(Path module, String name, String starter, boolean dependsOnOrders)
            throws Exception {
        writeInheritingModule(module, name, starter, dependsOnOrders, false);
    }

    private static void writeInheritingModule(
            Path module, String name, String starter, boolean dependsOnOrders, boolean importsBom)
            throws Exception {
        writeInheritingModule(module, name, starter, dependsOnOrders, importsBom, true);
    }

    /**
     * A module inheriting the reactor parent, with one route, one test class, and optionally the sibling. When
     * importsBom is set the module takes its dependency management from the reactor's own BOM module instead.
     */
    private static void writeInheritingModule(
            Path module, String name, String starter, boolean dependsOnOrders, boolean importsBom,
            boolean inheritsParent)
            throws Exception {
        Files.createDirectories(module);
        Files.writeString(module.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  COORDINATES_PLACEHOLDER
                  IMPORT_PLACEHOLDER
                  <dependencies>SIBLING_PLACEHOLDER<dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId>
                    <version>STARTER_PLACEHOLDER</version></dependency></dependencies>
                </project>
                """.replace("COORDINATES_PLACEHOLDER", inheritsParent
                ? "<parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>"
                  + "<relativePath>../pom.xml</relativePath></parent>"
                  + "<artifactId>" + name + "</artifactId>"
                : "<groupId>example</groupId><artifactId>" + name + "</artifactId><version>1</version>")
                .replace("IMPORT_PLACEHOLDER", importsBom
                        ? "<dependencyManagement><dependencies><dependency><groupId>example</groupId>"
                          + "<artifactId>scope-rules</artifactId><version>1</version>"
                          + "<type>pom</type><scope>import</scope>"
                          + "</dependency></dependencies></dependencyManagement>"
                        : "")
                .replace("STARTER_PLACEHOLDER", starter)
                .replace("SIBLING_PLACEHOLDER", dependsOnOrders
                        ? "<dependency><groupId>example</groupId><artifactId>orders</artifactId></dependency>"
                        : ""));
        Path routes = Files.createDirectories(module.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="NAME_PLACEHOLDER-route"><from uri="direct:start"/></route>
                </camelContext>
                """.replace("NAME_PLACEHOLDER", name));
        Path tests = Files.createDirectories(module.resolve("src/test/java/example"));
        String testClass = "reporting".equals(name) ? "BillingTest" : "OrdersTest";
        Files.writeString(tests.resolve(testClass + ".java"),
                "package example;\n\npublic class " + testClass + " {\n}\n");
    }

    @Test
    void anInheritedBomImportedAtTheProjectVersionResolvesAgainstTheSelectedModule(@TempDir Path tempDir)
            throws Exception {
        // Maven resolves ${project.version} against the module that inherits the import, not the POM that wrote
        // it, so where the import sits cannot change the framework version the application ends up with.
        assertFrameworkBomAtTheModuleVersion(tempDir.resolve("inherited"), true);
        assertFrameworkBomAtTheModuleVersion(tempDir.resolve("declared"), false);
    }

    /** A parent at 2.7.0 and an application at 2.7.6, with the framework BOM imported at ${project.version}. */
    private static void assertFrameworkBomAtTheModuleVersion(Path project, boolean importInParent) throws Exception {
        String frameworkImport = """
                <dependency><groupId>org.springframework.boot</groupId>
                  <artifactId>spring-boot-dependencies</artifactId><version>${project.version}</version>
                  <type>pom</type><scope>import</scope></dependency>
                """;
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>2.7.0</version><packaging>pom</packaging>
                <dependencyManagement><dependencies>
                  <dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>3.20.0</version>
                    <type>pom</type><scope>import</scope></dependency>
                  PARENT_IMPORT_PLACEHOLDER
                </dependencies></dependencyManagement></project>
                """.replace("PARENT_IMPORT_PLACEHOLDER", importInParent ? frameworkImport : ""));
        Path app = Files.createDirectories(project.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>2.7.0</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>spring-app</artifactId>
                  <version>2.7.6</version>
                  <dependencyManagement><dependencies>
                    APP_IMPORT_PLACEHOLDER
                  </dependencies></dependencyManagement>
                  <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies>
                </project>
                """.replace("APP_IMPORT_PLACEHOLDER", importInParent ? "" : frameworkImport));
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="project-version-bom-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        Properties config = configAfterInit(project);
        assertEquals("app", config.getProperty("project.sourcePath"), project::toString);
        assertEquals("3.20.0", config.getProperty("project.platformBomVersion"), project::toString);
        assertEquals("2.7.6", config.getProperty("project.springBootVersion"), project::toString);
    }

    /** The aggregator POM of a two-module Camel 4 reactor, returning the reactor root. */
    private static Path writeAggregator(Path reactor) throws Exception {
        Files.createDirectories(reactor);
        Files.writeString(reactor.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <modules><module>orders</module><module>billing</module></modules>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel.springboot</groupId><artifactId>camel-spring-boot-bom</artifactId>
                  <version>4.22.1</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement></project>
                """);
        return reactor;
    }

    /** Run init on the project, assert it succeeded, and return the configuration it wrote. */
    private static Properties configAfterInit(Path project) throws Exception {
        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(project, printer).doCall(), printer.output());
        Properties config = new Properties();
        try (var input = Files.newInputStream(project.resolve(".camel-kit/config.properties"))) {
            config.load(input);
        }
        return config;
    }

    /** A reactor module that declares its own Camel Spring Boot starter version and owns one XML route. */
    private static void writeStarterModule(Path module, String name, String starterVersion) throws Exception {
        writeStarterModule(module, name, starterVersion, null);
    }

    /** The same, additionally depending on the sibling "orders" named through the given group expression. */
    private static void writeStarterModule(Path module, String name, String starterVersion, String siblingGroup)
            throws Exception {
        writeStarterModule(module, name, starterVersion, siblingGroup, null);
    }

    /** The same, with the sibling dependency declared at the given Maven scope. */
    private static void writeStarterModule(
            Path module, String name, String starterVersion, String siblingGroup, String siblingScope)
            throws Exception {
        writeStarterModule(module, name, starterVersion, siblingGroup, siblingScope, null);
    }

    /** The same, with the sibling's scope supplied by the module's own dependency management instead. */
    private static void writeStarterModule(
            Path module, String name, String starterVersion, String siblingGroup, String siblingScope,
            String managedSiblingScope)
            throws Exception {
        Files.createDirectories(module);
        Files.writeString(module.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>NAME_PLACEHOLDER</artifactId><version>1</version>
                PROPERTIES_PLACEHOLDER
                MANAGEMENT_PLACEHOLDER
                <dependencies>SIBLING_PLACEHOLDER<dependency><groupId>org.apache.camel.springboot</groupId>
                <artifactId>camel-spring-boot-starter</artifactId>
                <version>STARTER_VERSION_PLACEHOLDER</version></dependency></dependencies></project>
                """.replace("NAME_PLACEHOLDER", name)
                .replace("MANAGEMENT_PLACEHOLDER", managedSiblingScope == null
                        ? ""
                        : "<dependencyManagement><dependencies><dependency><groupId>example</groupId>"
                          + "<artifactId>orders</artifactId><version>1</version><scope>" + managedSiblingScope
                          + "</scope></dependency></dependencies></dependencyManagement>")
                .replace("PROPERTIES_PLACEHOLDER", siblingGroup == null
                        ? "" : "<properties><company.group>example</company.group></properties>")
                .replace("SIBLING_PLACEHOLDER", siblingGroup == null
                        ? "" : "<dependency><groupId>" + siblingGroup + "</groupId>"
                               + "<artifactId>orders</artifactId><version>1</version>"
                               + (siblingScope == null ? "" : "<scope>" + siblingScope + "</scope>")
                               + "</dependency>")
                .replace("STARTER_VERSION_PLACEHOLDER", starterVersion));
        Path routes = Files.createDirectories(module.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="NAME_PLACEHOLDER-route"><from uri="direct:start"/></route>
                </camelContext>
                """.replace("NAME_PLACEHOLDER", name));
    }

    @Test
    void normalInitUsesEffectiveCamelAndFuseEvidenceFromLocalParent(@TempDir Path tempDir) throws Exception {
        assertInheritedVersionSelection(tempDir.resolve("managed-camel-four"), "3.22.0", "4.12.0", null,
                null, false, null);
        assertInheritedVersionSelection(tempDir.resolve("explicit-camel-four"), "3.22.0", null, "4.12.0",
                null, false, null);
        assertInheritedVersionSelection(tempDir.resolve("inherited-camel-three"), null, "3.22.0", null,
                null, true, "camel-upgrade");
        assertInheritedVersionSelection(tempDir.resolve("inherited-fuse"), "2.23.2", null, null,
                "7.11.1", true, "fuse");
    }

    private static void assertInheritedVersionSelection(
            Path project, String camelProperty, String importedCamelBom,
            String explicitDependencyVersion, String fuseBomVersion,
            boolean selected, String expectedFamily)
            throws Exception {
        Files.createDirectories(project);
        String properties = camelProperty == null
                ? "" : "<properties><camel.version>" + camelProperty
                       + "</camel.version></properties>";
        String camelBom = importedCamelBom == null ? "" : """
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                <version>VERSION_PLACEHOLDER</version><type>pom</type><scope>import</scope></dependency>
                """.replace("VERSION_PLACEHOLDER", importedCamelBom);
        String fuseBom = fuseBomVersion == null ? "" : """
                <dependency><groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                <version>VERSION_PLACEHOLDER</version><type>pom</type><scope>import</scope></dependency>
                """.replace("VERSION_PLACEHOLDER", fuseBomVersion);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                PROPERTIES_PLACEHOLDER<dependencyManagement><dependencies>CAMEL_BOM_PLACEHOLDER
                FUSE_BOM_PLACEHOLDER</dependencies></dependencyManagement></project>
                """.replace("PROPERTIES_PLACEHOLDER", properties).replace("CAMEL_BOM_PLACEHOLDER", camelBom)
                .replace("FUSE_BOM_PLACEHOLDER", fuseBom));

        Path app = Files.createDirectories(project.resolve("app"));
        String dependencyVersion = explicitDependencyVersion == null
                ? ""
                : "<version>" + explicitDependencyVersion + "</version>";
        String artifact = fuseBomVersion == null ? "camel-main" : "camel-core";
        Files.writeString(app.resolve("pom.xml"),
                """
                        <project><modelVersion>4.0.0</modelVersion><parent><groupId>example</groupId>
                        <artifactId>platform</artifactId><version>1</version><relativePath>../pom.xml</relativePath></parent>
                        <artifactId>application</artifactId><dependencies><dependency><groupId>org.apache.camel</groupId>
                        <artifactId>ARTIFACT_PLACEHOLDER</artifactId>DEPENDENCY_VERSION_PLACEHOLDER</dependency></dependencies></project>
                        """
                        .replace("ARTIFACT_PLACEHOLDER", artifact)
                        .replace("DEPENDENCY_VERSION_PLACEHOLDER", dependencyVersion));
        Path routes = Files.createDirectories(app.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="inherited-version-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(project, printer).doCall(), printer.output());
        String config = Files.readString(project.resolve(".camel-kit/config.properties"));
        if (selected) {
            assertTrue(config.contains("project.sourcePlatform=" + expectedFamily), config);
            assertTrue(config.contains("project.sourcePath=app"), config);
        } else {
            assertFalse(config.contains("project.sourcePlatform=camel-upgrade"), config);
        }
    }

    @Test
    void fuseInitAndGraphRegenerationStayInTheFuseModule(@TempDir Path tempDir) throws Exception {
        Path legacy = Files.createDirectories(tempDir.resolve("legacy"));
        Files.writeString(legacy.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>legacy-fuse</artifactId><version>1</version>
                <dependencyManagement><dependencies><dependency>
                <groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                <version>7.11.1</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement><dependencies>
                <dependency><groupId>org.apache.camel.springboot</groupId>
                <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies></project>
                """);
        Path legacyRoutes = Files.createDirectories(legacy.resolve("src/main/resources"));
        Files.writeString(legacyRoutes.resolve("fuse-routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="legacy-fuse-route"><from uri="direct:fuse"/></route>
                </camelContext>
                """);

        Path modern = Files.createDirectories(tempDir.resolve("modern"));
        Files.writeString(modern.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>modern-camel</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                <version>4.12.0</version></dependency></dependencies></project>
                """);
        Path modernRoutes = Files.createDirectories(modern.resolve("src/main/resources"));
        Files.writeString(modernRoutes.resolve("modern-routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="modern-camel-route"><from uri="direct:modern"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());
        Path configFile = tempDir.resolve(".camel-kit/config.properties");
        String config = Files.readString(configFile);
        assertTrue(config.contains("project.sourcePlatform=fuse"), config);
        assertTrue(config.contains("project.sourcePath=legacy"), config);
        Path graphFile = tempDir.resolve(".camel-kit/project-graph.json");
        var initialized = org.apache.camel.kit.graph.GraphSerializer.read(graphFile);
        assertTrue(initialized.hasNode("route:legacy-fuse-route"));
        assertFalse(initialized.hasNode("route:modern-camel-route"));
        assertTrue(initialized.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))));
        assertFalse(initialized.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "modern/pom.xml".equals(node.properties().get("file"))));

        var regenerate = new CommandRunner(new org.apache.camel.kit.command.graph.GraphGenerateCommand());
        assertEquals(0, regenerate.execute("--project-dir", tempDir.toString(), "-o", graphFile.toString()));
        var regenerated = org.apache.camel.kit.graph.GraphSerializer.read(graphFile);
        assertTrue(regenerated.hasNode("route:legacy-fuse-route"));
        assertFalse(regenerated.hasNode("route:modern-camel-route"),
                "Graph generation must retain the saved Fuse module boundary");
        assertTrue(regenerated.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))));
        assertFalse(regenerated.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "modern/pom.xml".equals(node.properties().get("file"))));
    }

    @Test
    void camelJmsFuseQualifierSelectsFuseDuringNormalInit(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>fuse-jms</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-jms</artifactId>
                <version>2.23.2.fuse-7_11_1-00015</version></dependency></dependencies></project>
                """);
        Path routes = Files.createDirectories(tempDir.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="fuse-jms-route"><from uri="direct:start"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        assertEquals(0, initCommand(tempDir, printer).doCall(), printer.output());
        String config = Files.readString(tempDir.resolve(".camel-kit/config.properties"));
        assertTrue(config.contains("project.sourcePath=.\n") || config.contains("project.sourcePath=.\r\n"),
                "A workspace-root source scope is saved as '.', never as an empty value: " + config);
        assertTrue(config.contains("project.sourcePlatform=fuse"), config);
        var graph = org.apache.camel.kit.graph.GraphSerializer.read(tempDir.resolve(".camel-kit/project-graph.json"));
        assertTrue(graph.hasNode("route:fuse-jms-route"));
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                .anyMatch(node -> "camel-version-evidence".equals(node.properties().get("kind"))
                        && "dependency camel-jms".equals(node.properties().get("source"))
                        && "2.23.2.fuse-7_11_1-00015".equals(node.properties().get("version"))));
    }

    @Test
    void initRequiresOneModuleWhenSeveralFuseApplicationsAreDetected(@TempDir Path tempDir) throws Exception {
        for (String module : List.of("billing", "orders")) {
            Path app = Files.createDirectories(tempDir.resolve(module));
            Files.writeString(app.resolve("pom.xml"), """
                    <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                    <artifactId>fuse-app</artifactId><version>1</version><dependencyManagement><dependencies>
                    <dependency><groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                    <version>7.11.1</version><type>pom</type><scope>import</scope></dependency>
                    </dependencies></dependencyManagement></project>
                    """);
            Path routes = Files.createDirectories(app.resolve("src/main/resources"));
            Files.writeString(routes.resolve("routes.xml"), """
                    <camelContext xmlns="http://camel.apache.org/schema/spring">
                      <route id="%s-route"><from uri="direct:start"/></route>
                    </camelContext>
                    """.replace("%s", module));
        }
        Path modern = Files.createDirectories(tempDir.resolve("new-app"));
        Files.writeString(modern.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>modern</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                <version>4.12.0</version></dependency></dependencies></project>
                """);
        Path modernRoutes = Files.createDirectories(modern.resolve("src/main/resources"));
        Files.writeString(modernRoutes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="modern-only"><from uri="direct:modern"/></route>
                </camelContext>
                """);

        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(tempDir, printer);
        command.sourcePlatform = "fuse";
        assertEquals(1, command.doCall(), printer.output());
        assertTrue(printer.output().contains("Several fuse application modules"), printer.output());
        assertFalse(Files.exists(tempDir.resolve(".camel-kit")),
                "Ambiguous module selection must be resolved before init writes workspace files");
    }

    @Test
    void dryRunListsPlannedChangesAndWritesNothing(@TempDir Path tempDir) throws Exception {
        Path project = tempDir.resolve("orders");
        Files.createDirectories(project);
        Files.writeString(project.resolve("AGENTS.md"), "# Team rules\n");
        Files.writeString(project.resolve("mvnw"), "#!/bin/sh\n# project wrapper\n");
        CapturingPrinter printer = new CapturingPrinter();
        InitCommand command = initCommand(project, printer);
        command.dryRun = true;

        assertEquals(0, command.doCall(), printer.output());

        assertFalse(Files.exists(project.resolve(".camel-kit")));
        assertEquals("# Team rules\n", Files.readString(project.resolve("AGENTS.md")));
        try (var files = Files.list(project)) {
            assertEquals(2, files.count());
        }
        assertTrue(printer.output().lines().anyMatch(line -> line.contains("merge") && line.contains("AGENTS.md")),
                printer.output());
        assertTrue(printer.output().lines().anyMatch(line -> line.contains("preserve") && line.endsWith("mvnw")),
                printer.output());
        assertTrue(printer.output().lines().anyMatch(line -> line.contains("create") && line.contains("CLAUDE.md")),
                printer.output());
    }

    @Test
    void initializedProjectStillRequiresForceAndRejectsUnknownReplacement(@TempDir Path tempDir) throws Exception {
        Path project = tempDir.resolve("orders");
        assertEquals(0, initCommand(project, new CapturingPrinter()).doCall());

        CapturingPrinter refused = new CapturingPrinter();
        assertEquals(1, initCommand(project, refused).doCall());
        assertTrue(refused.output().contains("Project already initialized"), refused.output());

        CapturingPrinter rejected = new CapturingPrinter();
        InitCommand command = initCommand(project, rejected);
        command.force = true;
        command.replace = java.util.List.of("pom.xml");
        assertEquals(1, command.doCall());
        assertTrue(rejected.output().contains("Cannot replace 'pom.xml'"), rejected.output());
    }

    @Test
    void reinitializationReportsNarrowedToolsAndPreviewsAnExplicitReset(@TempDir Path project) throws Exception {
        var output = new CapturingPrinter();
        var init = initCommand(project, output);
        init.ai = "qwen";
        assertEquals(0, init.doCall(), output.output());
        String relative = ".qwen/settings.json";
        Path file = project.resolve(relative);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var config = json.readTree(file.toFile());
        ((com.fasterxml.jackson.databind.node.ArrayNode) config.at("/mcpServers/camel/includeTools")).remove(0);
        json.writeValue(file.toFile(), config);
        var regenerate = initCommand(project, output);
        regenerate.ai = "qwen";
        regenerate.force = true;
        assertEquals(0, regenerate.doCall(), output.output());
        assertTrue(output.output().contains("Kept narrower MCP tool list for 'camel'"), output.output());
        var before = Files.readString(file);
        var preview = initCommand(project, output);
        preview.ai = "qwen";
        preview.force = true;
        preview.replace = java.util.List.of(relative);
        preview.dryRun = true;
        assertEquals(0, preview.doCall(), output.output());
        assertTrue(
                output.output().lines().anyMatch(line -> line.contains("reset tool lists") && line.contains(relative)),
                output.output());
        assertEquals(before, Files.readString(file));
    }

    private static InitCommand initCommand(Path project, CapturingPrinter printer) {
        CamelKitMain main = new CamelKitMain() {
            @Override
            public void printBanner() {
                // Keep command-level tests independent of terminal image support.
            }
        };
        main.disableTui();
        main.setOut(printer);
        InitCommand command = new InitCommand(main);
        command.projectName = project.toString();
        command.ai = "claude";
        command.citrusVersion = "default";
        command.noFetch = true;
        return command;
    }

    private static final class CapturingPrinter implements Printer {
        private final StringBuilder output = new StringBuilder();

        @Override
        public void println() {
            output.append(System.lineSeparator());
        }

        @Override
        public void println(String line) {
            output.append(line).append(System.lineSeparator());
        }

        @Override
        public void print(String value) {
            output.append(value);
        }

        String output() {
            return output.toString();
        }
    }
}
