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

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.config.CamelCli;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.output.Printer;
import org.apache.camel.kit.workflow.WorkflowManifestLoader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class VersionPlaceholderResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void knowledgeCoordinatesCanMoveTogetherWithoutChangingTheReleasedDefault() throws Exception {
        DistributionConfig defaults = DistributionConfig.loadFromClasspathOrDefaults();
        DistributionConfig migrated = DistributionConfig.loadWithOverrides(tempDir.resolve("absent.properties"),
                java.util.List.of("knowledge.mcp.group-id=org.apache.camel", "knowledge.mcp.version=0.0.3-SNAPSHOT"));
        for (String name : AgentRegistry.names()) {
            var agent = AgentRegistry.get(name);
            Path root = tempDir.resolve(name);
            for (var cli : java.util.List.of(CamelCli.JBANG, new CamelCli("launcher", "camel"))) {
                for (var dist : java.util.List.of(defaults, migrated)) {
                    var ctx = new InitContext(
                            agent, name, root, root, root, "camel kit", dist, true,
                            Printer.noop(), ManagedFiles.unrestricted(root), cli);
                    new McpConfigGenerator().generate(ctx, WorkflowManifestLoader.loadDefault());
                    String config = Files.readString(root.resolve(agent.mcpConfigPath()));
                    assertTrue(config.contains(dist.knowledgeMcpGroupId() + ":camel-kit-knowledge-mcp:"
                                               + dist.knowledgeMcpVersion() + ":runner"),
                            name);
                    assertEquals(cli.launcher(), config.contains(CamelCli.RUNNER), name);
                }
            }
        }
    }

    @Test
    void switchingAndRegeneratingKeepNarrowerPermissionsAndUnrelatedServers() throws Exception {
        for (String name : java.util.List.of("qwen", "codex")) {
            var agent = AgentRegistry.get(name);
            Path root = tempDir.resolve(name);
            Path file = root.resolve(agent.mcpConfigPath());
            var dist = DistributionConfig.loadBundled();
            var generator = new McpConfigGenerator();
            var workflow = WorkflowManifestLoader.loadDefault();
            generator.generate(new InitContext(
                    agent, name, root, root, root, "camel kit", dist, true,
                    Printer.noop(), ManagedFiles.unrestricted(root), CamelCli.JBANG), workflow);
            if (name.equals("qwen")) {
                var json = new com.fasterxml.jackson.databind.ObjectMapper();
                var parsed = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(file.toFile());
                var servers = (com.fasterxml.jackson.databind.node.ObjectNode) parsed.get("mcpServers");
                ((com.fasterxml.jackson.databind.node.ObjectNode) servers.get("camel")).putArray("includeTools")
                        .add("camel_catalog_components");
                servers.putObject("personal").put("command", "custom");
                json.writeValue(file.toFile(), parsed);
            } else {
                String config = Files.readString(file).replaceFirst("enabled_tools = [^\n]+",
                        "enabled_tools = [\"camel_catalog_components\"]\ndisabled_tools = [\"private_tool\"]");
                Files.writeString(file, config + "\n[mcp_servers.personal]\ncommand = \"custom\"\n");
            }
            var ctx = new InitContext(
                    agent, name, root, root, root, "camel kit", dist, true,
                    Printer.noop(), ManagedFiles.unrestricted(root), new CamelCli("launcher", "camel"));
            generator.generate(ctx, workflow);
            String migrated = Files.readString(file);
            assertTrue(migrated.contains("custom"));
            if (name.equals("qwen")) {
                var parsed = new com.fasterxml.jackson.databind.ObjectMapper().readTree(migrated);
                assertEquals(1, parsed.at("/mcpServers/camel/includeTools").size());
                assertEquals("camel_catalog_components", parsed.at("/mcpServers/camel/includeTools/0").asText());
            } else {
                var parsed = org.tomlj.Toml.parse(migrated);
                assertEquals(java.util.List.of("camel_catalog_components"),
                        parsed.getArray("mcp_servers.camel.enabled_tools").toList());
                assertEquals(java.util.List.of("private_tool"),
                        parsed.getArray("mcp_servers.camel.disabled_tools").toList());
            }
            generator.generate(ctx, workflow);
            assertEquals(migrated, Files.readString(file));
            Path runner = root.resolve(CamelCli.RUNNER);
            if ("qwen".equals(name)) {
                var process = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        CamelCli.RUNNER).directory(root.toFile()).redirectErrorStream(true).start();
                assertTrue(process.waitFor(40, java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(1, process.exitValue());
                assertTrue(new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                        .contains("Expected --repos"));
                Files.writeString(runner.resolveSibling("citrus-runner-pom.xml"), "local edits");
            }
            var replace = ManagedFiles.open(root, java.util.List.of(agent.mcpConfigPath()), name);
            generator.generate(new InitContext(
                    agent, name, root, root, root, "camel kit", dist, true, Printer.noop(),
                    replace, new CamelCli("jbang", "/local/jbang")), workflow);
            String restored = Files.readString(file);
            assertFalse(restored.contains("/local/jbang"));
            assertTrue(restored.contains("custom"));
            assertTrue(restored.contains("camel_openapi_mock_guidance"));
            assertFalse(Files.exists(runner));
            if ("codex".equals(name)) {
                assertTrue(restored.contains("private_tool"));
                assertFalse(Files.exists(runner.resolveSibling("citrus-runner-pom.xml")));
            } else {
                assertEquals("local edits", Files.readString(runner.resolveSibling("citrus-runner-pom.xml")));
            }
        }
    }

    @Test
    void substitutesVersionPlaceholdersAndPreservesOtherBraces() throws Exception {
        Path mdFile = tempDir.resolve("test.md");
        Files.writeString(mdFile, """
                jackson: {}
                ${quarkus.platform.version}
                {COMMAND_PREFIX} graph stats
                Runtime property placeholder: {{CAMEL_VERSION}}
                Version: {QUARKUS_PLATFORM_VERSION}
                MCP: {CAMEL_MCP_VERSION}
                Repositories: {CAMEL_MCP_REPOS}
                Forage:
                {FORAGE_VERSION_TABLE}
                Selected Citrus: {CITRUS_VERSION}
                """);
        new VersionPlaceholderResolver().substitute(mdFile);

        String result = Files.readString(mdFile);
        DistributionConfig dist = DistributionConfig.loadFromClasspathOrDefaults();
        assertTrue(result.contains("jackson: {}"), "YAML empty map must be preserved");
        assertTrue(result.contains("${quarkus.platform.version}"), "Maven property must be preserved");
        assertTrue(result.contains("{COMMAND_PREFIX} graph stats"), "Non-version placeholder must be preserved");
        assertTrue(result.contains("{{CAMEL_VERSION}}"), "Camel runtime property placeholder must be preserved");
        assertTrue(result.contains("{CITRUS_VERSION}"), "Project-selected Citrus version must be preserved");
        assertTrue(result.contains(dist.quarkusPlatformVersion()), "Version placeholder must be resolved");
        assertTrue(result.contains(dist.camelMcpVersion()), "MCP version placeholder must be resolved");
        assertTrue(result.contains(dist.camelMcpRepos()), "MCP repository placeholder must be resolved");
        for (var entry : dist.forageVersionMappings().entrySet()) {
            assertTrue(result.contains("| " + entry.getKey() + " | " + entry.getValue() + " |"));
        }
        assertFalse(result.contains("{QUARKUS_PLATFORM_VERSION}"), "Version placeholder must not remain");
        assertFalse(result.contains("{FORAGE_VERSION_TABLE}"), "Forage table placeholder must not remain");
    }

    @Test
    void skipsFilesWithoutVersionPlaceholders() throws Exception {
        Path mdFile = tempDir.resolve("plain.md");
        String original = "No placeholders here. Just some text with {braces} and ${maven}.";
        Files.writeString(mdFile, original);

        new VersionPlaceholderResolver().substitute(mdFile);

        assertEquals(original, Files.readString(mdFile), "File without version placeholders must not change");
    }

    @Test
    void substitutesCommandPrefixWhenProvided() throws Exception {
        Path mdFile = tempDir.resolve("command.md");
        Files.writeString(mdFile, "Run {COMMAND_PREFIX} graph stats");

        new VersionPlaceholderResolver().substitute(
                mdFile, DistributionConfig.loadFromClasspathOrDefaults(), "camel kit");

        assertEquals("Run camel kit graph stats", Files.readString(mdFile));
    }
}
