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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.kit.config.AgentConfig;
import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.config.OpenCodeProjectConfig;
import org.apache.camel.kit.output.Printer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class OpenCodeGeneratorTest {

    @TempDir
    Path tempDir;

    private static void assertManagedEntriesWritten(JsonNode config) {
        // Check exact tool permissions are "allow"
        assertTrue(config.path("permission").has("camel_camel_catalog_components"),
                "Should have exact tool permission");
        assertEquals("allow", config.path("permission").path("camel_camel_catalog_components").asText());
        assertEquals("allow", config.path("permission").path("camel-knowledge_camel_docs_search").asText());
        assertEquals("allow", config.path("permission").path("citrus_citrus_catalog_actions").asText());

        // Check wildcard fallbacks are "ask"
        assertEquals("ask", config.path("permission").path("camel_*").asText());
        assertEquals("ask", config.path("permission").path("camel-knowledge_*").asText());
        assertEquals("ask", config.path("permission").path("citrus_*").asText());

        // Check that wildcards precede exact grants (OpenCode matches rules in order)
        java.util.List<String> keys = new java.util.ArrayList<>();
        config.path("permission").fieldNames().forEachRemaining(keys::add);
        int camelWildcardPos = keys.indexOf("camel_*");
        int camelKnowledgeWildcardPos = keys.indexOf("camel-knowledge_*");
        int citrusWildcardPos = keys.indexOf("citrus_*");
        int camelExactPos = keys.indexOf("camel_camel_catalog_components");
        int knowledgeExactPos = keys.indexOf("camel-knowledge_camel_docs_search");
        int citrusExactPos = keys.indexOf("citrus_citrus_catalog_actions");

        assertTrue(camelWildcardPos < camelExactPos,
                "camel_* wildcard must precede exact camel tool permissions");
        assertTrue(camelKnowledgeWildcardPos < knowledgeExactPos,
                "camel-knowledge_* wildcard must precede exact camel-knowledge tool permissions");
        assertTrue(citrusWildcardPos < citrusExactPos,
                "citrus_* wildcard must precede exact citrus tool permissions");

        // Check MCP server config
        assertEquals("local", config.path("mcp").path("camel").path("type").asText());
        assertEquals(120000, config.path("mcp").path("camel").path("timeout").asInt());
        assertEquals(120000, config.path("mcp").path("camel-knowledge").path("timeout").asInt());
        assertEquals(120000, config.path("mcp").path("citrus").path("timeout").asInt());
        assertFalse(config.path("mcp").path("camel").has("autoApprove"));
    }

    private InitContext createContext() {
        return createContext("camel-kit");
    }

    private InitContext createContext(String commandPrefix) {
        return createContext(commandPrefix, true);
    }

    private InitContext createContext(String commandPrefix, boolean withCitrusMcp) {
        return createContext(commandPrefix, withCitrusMcp, tempDir);
    }

    private InitContext createContext(String commandPrefix, boolean withCitrusMcp, Path root) {
        AgentConfig agent = AgentRegistry.get("opencode");
        String agentBaseFolder = agent.folder().substring(0, agent.folder().lastIndexOf("/"));
        Path commandsDir = root.resolve(agent.folder());
        Path skillsDir = root.resolve(agentBaseFolder + "/skills");
        return new InitContext(
                agent, "opencode", commandsDir, skillsDir, root,
                commandPrefix, DistributionConfig.loadFromClasspathOrDefaults(),
                withCitrusMcp, Printer.noop());
    }

    @Test
    void generatesAgentsMd() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path agentsMd = tempDir.resolve("AGENTS.md");
        assertTrue(Files.exists(agentsMd));
        String content = Files.readString(agentsMd);
        assertTrue(content.contains("/camel-start"));
        assertTrue(content.contains("Laws"));
        assertTrue(content.contains("config.properties"));
        assertTrue(content.contains("camel-kit graph stats"));
    }

    @Test
    void generatesAgentDefinitions() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path agentsDir = tempDir.resolve(".opencode/agents");
        assertTrue(Files.isDirectory(agentsDir));
        assertTrue(Files.exists(agentsDir.resolve("brainstormer.md")));
        assertTrue(Files.exists(agentsDir.resolve("planner.md")));
        assertTrue(Files.exists(agentsDir.resolve("implementer.md")));
        assertTrue(Files.exists(agentsDir.resolve("validator.md")));
        assertTrue(Files.exists(agentsDir.resolve("tester.md")));
        assertTrue(Files.exists(agentsDir.resolve("migrator.md")));
        assertTrue(Files.exists(agentsDir.resolve("executor.md")));
        assertTrue(Files.exists(agentsDir.resolve("researcher.md")));
        assertTrue(Files.exists(agentsDir.resolve("reviewer.md")));
        assertTrue(Files.exists(agentsDir.resolve("camel-ship-worker.md")));

        AgentDescriptor descriptor = AgentRegistry.descriptor("opencode");
        Set<String> registeredAgents = descriptor.templates().stream()
                .map(AgentDescriptor.TemplateInstall::target)
                .filter(target -> target.startsWith(".opencode/agents/"))
                .collect(Collectors.toSet());
        assertEquals(Set.of(
                ".opencode/agents/brainstormer.md",
                ".opencode/agents/camel-ship-worker.md",
                ".opencode/agents/executor.md",
                ".opencode/agents/implementer.md",
                ".opencode/agents/migrator.md",
                ".opencode/agents/planner.md",
                ".opencode/agents/researcher.md",
                ".opencode/agents/reviewer.md",
                ".opencode/agents/tester.md",
                ".opencode/agents/validator.md"), registeredAgents);
    }

    @Test
    void generatedAgentDefinitionsHaveDescriptions() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        for (String name : new String[]{
                "brainstormer", "camel-ship-worker", "executor", "implementer", "migrator", "planner",
                "researcher", "reviewer", "tester", "validator"
        }) {
            String content = Files.readString(tempDir.resolve(".opencode/agents/" + name + ".md"));
            assertTrue(Pattern.compile("(?m)^description: \\S.+$").matcher(content).find(), name);
        }
    }

    @Test
    void phaseAgentsHaveScopedArtifactWrites() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        String brainstormer = Files.readString(
                tempDir.resolve(".opencode/agents/brainstormer.md"));
        String planner = Files.readString(tempDir.resolve(".opencode/agents/planner.md"));
        String validator = Files.readString(tempDir.resolve(".opencode/agents/validator.md"));

        assertTrue(brainstormer.contains("permission:"));
        assertTrue(brainstormer.contains("\"docs/**\": allow"));
        assertTrue(brainstormer.contains("\".camel-kit/pipeline.json\": allow"));
        assertTrue(brainstormer.contains("\".camel-kit/project-snapshot.md\": allow"));
        assertTrue(planner.contains("\"docs/camel-kit/**\": allow"));
        assertTrue(validator.contains("\"docs/camel-kit/*/validation-report.md\": allow"));
        assertTrue(validator.contains("\"docs/validation-report-*.md\": allow"));
        assertTrue(validator.contains("subagent: deny"));
        assertTrue(validator.contains("bounded validation analysis"));
        assertFalse(validator.contains("follow those instructions exactly"));
        assertFalse(brainstormer.contains("\nedit:"));
        assertFalse(planner.contains("\nedit:"));
        assertFalse(validator.contains("\nedit:"));
        assertTrue(brainstormer.contains("mode: subagent"));
        assertTrue(brainstormer.contains("steps: 200"));
    }

    @Test
    void implementerHasFullAccess() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        String content = Files.readString(
                tempDir.resolve(".opencode/agents/implementer.md"));
        assertTrue(content.contains("edit: allow"));
        assertTrue(content.contains("\"rm -rf *\": deny"));
        assertTrue(content.contains("steps: 50"));
    }

    @Test
    void testerHasPathScopedEdits() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        String content = Files.readString(
                tempDir.resolve(".opencode/agents/tester.md"));
        assertTrue(content.contains("\"src/test/**\": allow"));
        assertTrue(content.contains("\"test/**\": allow"));
        assertTrue(content.contains("\"*\": ask"));
    }

    @Test
    void executorHasScopedLeafDelegation() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        String content = Files.readString(
                tempDir.resolve(".opencode/agents/executor.md"));
        assertTrue(content.contains("mode: primary"));
        String subagentPermissions = content.substring(
                content.indexOf("  subagent:"), content.indexOf("steps:"));
        assertTrue(subagentPermissions.contains("\"*\": deny"));
        assertTrue(subagentPermissions.contains("implementer: allow"));
        assertTrue(subagentPermissions.contains("migrator: allow"));
        assertTrue(subagentPermissions.contains("planner: allow"));
        assertTrue(subagentPermissions.contains("researcher: allow"));
        assertTrue(subagentPermissions.contains("reviewer: allow"));
        assertTrue(subagentPermissions.contains("tester: allow"));
        assertFalse(subagentPermissions.contains("validator: allow"));
        assertTrue(content.contains("steps: 100"));
    }

    @Test
    void reviewLeavesAreReadOnlyAndCannotDelegate() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        for (String name : new String[]{"researcher", "reviewer"}) {
            String content = Files.readString(
                    tempDir.resolve(".opencode/agents/" + name + ".md"));
            assertTrue(content.contains("edit: deny"));
            assertTrue(content.contains("bash: deny"));
            assertTrue(content.contains("subagent: deny"));
        }
    }

    @Test
    void shipWorkerIsReadOnlyAndCannotRedispatch() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        String content = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertFalse(content.contains("\"*\": deny"),
                "Ship worker must not use catch-all deny which blocks external_directory access");
        assertTrue(content.contains("edit: deny"),
                "Ship worker must deny edit tool");
        assertTrue(content.contains("write: deny"),
                "Ship worker must deny write tool");
        assertTrue(content.contains("bash: deny"),
                "Ship worker must deny bash tool");
        assertTrue(content.contains("subagent: deny"),
                "Ship worker must deny subagent tool");
        assertTrue(content.contains("mcp: deny"),
                "Ship worker must deny MCP tools to block inherited MCP access");
        assertTrue(content.contains("camel_*: deny"),
                "Ship worker must deny inherited camel MCP tool actions");
        assertTrue(content.contains("camel-knowledge_*: deny"),
                "Ship worker must deny inherited camel-knowledge MCP tool actions");
        assertTrue(content.contains("citrus_*: deny"),
                "Ship worker must deny inherited citrus MCP tool actions");
        assertFalse(content.contains("read: allow"),
                "Ship worker must not unconditionally allow read to preserve per-path restrictions");
        assertFalse(content.contains("edit: allow"));
        assertFalse(content.contains("bash: allow"));
        assertFalse(content.contains("subagent: allow"));
    }

    @Test
    void shipWorkerDeniesCustomInheritedMcpServers() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path configFile = tempDir.resolve("opencode.json");
        com.fasterxml.jackson.databind.node.ObjectNode config
                = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(configFile.toFile());
        com.fasterxml.jackson.databind.node.ObjectNode probe = new ObjectMapper().createObjectNode();
        probe.put("type", "local");
        probe.set("command", new ObjectMapper().createArrayNode().add("echo"));
        probe.put("enabled", true);
        ((com.fasterxml.jackson.databind.node.ObjectNode) config.path("mcp")).set("probe", probe);
        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("probe_*: deny"),
                "Ship worker must deny custom inherited MCP server tools");
        assertTrue(worker.contains("camel_*: deny"),
                "Ship worker must still deny bundled camel MCP server tools");
        assertTrue(worker.contains("camel-knowledge_*: deny"),
                "Ship worker must still deny bundled camel-knowledge MCP server tools");
    }

    @Test
    void keepsMcpConfigCompatibleWithReleasedOpenCodeSchemas() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        JsonNode config = new ObjectMapper().readTree(
                Files.readString(tempDir.resolve("opencode.json")));
        assertFalse(config.has("subagent_depth"));
        for (String server : new String[]{"camel", "camel-knowledge", "citrus"}) {
            assertFalse(config.path("mcp").path(server).has("autoApprove"));
            assertFalse(config.path("mcp").path(server).has("alwaysAllow"));
        }
        // Wildcard fallbacks should be "ask"
        assertEquals("ask", config.path("permission").path("camel_*").asText());
        assertEquals("ask", config.path("permission").path("camel-knowledge_*").asText());
        assertEquals("ask", config.path("permission").path("citrus_*").asText());
    }

    @Test
    void mergesManagedOpenCodeConfigWithoutDiscardingUserSettings() throws Exception {
        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "theme": "custom",
                  "permission": {"bash": "deny", "camel_*": "allow"},
                  "mcp": {
                    "custom": {"type": "remote", "url": "https://example.test/mcp"},
                    "camel": {"type": "local", "autoApprove": ["legacy"]}
                  }
                }
                """);

        new OpenCodeGenerator().generate(createContext());

        JsonNode config = new ObjectMapper().readTree(tempDir.resolve("opencode.json").toFile());
        assertEquals("custom", config.path("theme").asText());
        assertEquals("deny", config.path("permission").path("bash").asText());
        assertEquals("ask", config.path("permission").path("camel_*").asText());
        assertEquals("https://example.test/mcp", config.path("mcp").path("custom").path("url").asText());
        assertFalse(config.path("mcp").path("camel").has("autoApprove"));
    }

    @Test
    void mergesJsoncAndScalarPermissionWithoutDiscardingUserSettings() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile, "\uFEFF" + """
                {
                  // OpenCode accepts JSONC in project configuration.
                  "theme": "custom",
                  "permission": /* Keep this permission comment. */ "deny",
                  "mcp": {
                    /* This server belongs to the user. */
                    "custom": {"type": "remote", "url": "https://example.test/mcp"},
                  },
                }
                """);

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.preflight(createContext());
        generator.generate(createContext());

        JsonNode config = readOpenCodeConfig(configFile);
        assertFalse(Files.exists(tempDir.resolve("opencode.json")));
        assertEquals("custom", config.path("theme").asText());
        assertEquals("deny", config.path("permission").path("*").asText());
        // Wildcard fallbacks should be "ask"
        assertEquals("ask", config.path("permission").path("camel_*").asText());
        assertEquals("ask", config.path("permission").path("camel-knowledge_*").asText());
        assertEquals("ask", config.path("permission").path("citrus_*").asText());
        assertEquals("https://example.test/mcp", config.path("mcp").path("custom").path("url").asText());
        String preserved = Files.readString(configFile);
        assertTrue(preserved.startsWith("\uFEFF"));
        assertTrue(preserved.contains("// OpenCode accepts JSONC in project configuration."));
        assertTrue(preserved.contains("/* Keep this permission comment. */"));
        assertTrue(preserved.contains("/* This server belongs to the user. */"));
    }

    @Test
    void treatsAnEmptyExistingConfigAsOpenCodeDoes() throws Exception {
        Path configFile = Files.createFile(tempDir.resolve("opencode.json"));

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.preflight(createContext());
        generator.generate(createContext());

        JsonNode config = new ObjectMapper().readTree(configFile.toFile());
        assertEquals("ask", config.path("permission").path("camel_*").asText());
        assertTrue(config.path("mcp").has("camel"));
    }

    @Test
    void treatsAWhitespaceOnlyExistingConfigAsEmpty() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile, "\uFEFF \r\n\t\n");

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.preflight(createContext());
        generator.generate(createContext());

        assertManagedEntriesWritten(readOpenCodeConfig(configFile));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void writesThroughASymlinkedConfig() throws Exception {
        Path real = Files.createDirectory(tempDir.resolve("dotfiles")).resolve("opencode.json");
        Files.writeString(real, "{\"permission\": {\"bash\": \"deny\"}, \"mcp\": {}}\n");
        Path link = Files.createSymbolicLink(tempDir.resolve("opencode.json"), real);

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.preflight(createContext());
        generator.generate(createContext());

        assertTrue(Files.isSymbolicLink(link));
        JsonNode config = readOpenCodeConfig(real);
        assertEquals("deny", config.path("permission").path("bash").asText());
        assertManagedEntriesWritten(config);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void treatsAliasedLayersAsOneFile() throws Exception {
        Path real = tempDir.resolve("opencode.json");
        Files.writeString(real, "{\"permission\": {\"bash\": \"deny\"}, \"mcp\": {}}\n");
        Files.createSymbolicLink(tempDir.resolve("opencode.jsonc"), real);

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.preflight(createContext());
        generator.generate(createContext());
        String afterFirstGeneration = Files.readString(real);
        generator.generate(createContext());

        assertEquals(afterFirstGeneration, Files.readString(real));
        JsonNode config = readOpenCodeConfig(real);
        assertEquals("deny", config.path("permission").path("bash").asText());
        assertManagedEntriesWritten(config);
    }

    @Test
    void leavesFreshDefaultConfigByteIdenticalOnSecondGeneration() throws Exception {
        Path configFile = tempDir.resolve("opencode.json");
        assertFalse(Files.exists(configFile));

        assertFirstRegenerationIsByteStable(configFile);

        JsonNode config = readOpenCodeConfig(configFile);
        assertEquals("ask", config.path("permission").path("camel_*").asText());
        assertTrue(config.path("mcp").has("camel"));
    }

    @Test
    void consolidatesManagedEntriesInTheHighestPrecedenceProjectConfigFile() throws Exception {
        List<String> configFiles = List.of(
                "opencode.json",
                "opencode.jsonc",
                ".opencode/opencode.json",
                ".opencode/opencode.jsonc");
        for (int i = 0; i < configFiles.size(); i++) {
            Path configFile = tempDir.resolve(configFiles.get(i));
            Files.createDirectories(configFile.getParent());
            Files.writeString(configFile, String.format(Locale.ROOT,
                    """
                            {
                              // Keep root comment %d.
                              "theme": "custom-%d",
                              "permission": {
                                // Keep permission comment %d.
                                "custom_%d": "deny",
                                "camel_*": /* Keep managed permission comment %d. */ "allow" /* Keep trailing permission comment %d. */
                              },
                              "mcp": {
                                // Keep custom MCP comment %d.
                                "custom-%d": {"type": "remote", "url": "https://example.test/%d"},
                                "camel": {
                                  // Keep managed MCP comment %d.
                                  "type": "local",
                                  "autoApprove": ["legacy"]
                                } /* Keep trailing MCP comment %d. */
                              }
                            }
                            """,
                    i, i, i, i, i, i, i, i, i, i, i));
        }

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.generate(createContext());
        List<String> afterFirstGeneration = configFiles.stream()
                .map(tempDir::resolve)
                .map(path -> assertDoesNotThrow(() -> Files.readString(path)))
                .toList();
        generator.generate(createContext());

        for (int i = 0; i < configFiles.size(); i++) {
            JsonNode config = readOpenCodeConfig(tempDir.resolve(configFiles.get(i)));
            String preserved = Files.readString(tempDir.resolve(configFiles.get(i)));
            assertEquals(afterFirstGeneration.get(i), preserved, configFiles.get(i));
            assertTrue(preserved.contains("// Keep root comment " + i + "."));
            assertTrue(preserved.contains("// Keep permission comment " + i + "."));
            assertTrue(preserved.contains("/* Keep managed permission comment " + i + ". */"));
            assertTrue(preserved.contains("/* Keep trailing permission comment " + i + ". */"));
            assertTrue(preserved.contains("// Keep custom MCP comment " + i + "."));
            assertTrue(preserved.contains("// Keep managed MCP comment " + i + "."));
            assertTrue(preserved.contains("/* Keep trailing MCP comment " + i + ". */"));
            assertEquals("custom-" + i, config.path("theme").asText());
            assertEquals("deny", config.path("permission").path("custom_" + i).asText());
            assertEquals("https://example.test/" + i,
                    config.path("mcp").path("custom-" + i).path("url").asText());
            if (i == configFiles.size() - 1) {
                assertEquals("ask", config.path("permission").path("camel_*").asText());
                assertTrue(config.path("mcp").has("camel"));
                assertFalse(config.path("mcp").path("camel").has("autoApprove"));
            } else {
                assertFalse(config.path("permission").has("camel_*"));
                assertFalse(config.path("mcp").has("camel"));
            }
        }
    }

    @Test
    void appendsManagedPermissionsAfterHigherPrecedenceUserWildcards() throws Exception {
        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "permission": {"camel_*": "allow"},
                  "mcp": {"camel": {"type": "local", "autoApprove": ["legacy"]}}
                }
                """);
        Files.writeString(tempDir.resolve("opencode.jsonc"), """
                {
                  "permission": {"*": "deny"},
                  "mcp": {"custom": {"type": "remote", "url": "https://example.test/mcp"}}
                }
                """);

        new OpenCodeGenerator().generate(createContext());

        JsonNode lower = readOpenCodeConfig(tempDir.resolve("opencode.json"));
        assertFalse(lower.path("permission").has("camel_*"));
        assertFalse(lower.path("mcp").has("camel"));

        Path higherFile = tempDir.resolve("opencode.jsonc");
        JsonNode higher = readOpenCodeConfig(higherFile);
        assertEquals("deny", higher.path("permission").path("*").asText());
        assertEquals("ask", higher.path("permission").path("camel_*").asText());
        assertTrue(Files.readString(higherFile).indexOf("\"*\"")
                   < Files.readString(higherFile).indexOf("\"camel_*\""));
        assertEquals("https://example.test/mcp", higher.path("mcp").path("custom").path("url").asText());
        assertTrue(higher.path("mcp").has("camel"));
    }

    @Test
    void reordersCurrentManagedPermissionsAfterAUserWildcard() throws Exception {
        Path configFile = tempDir.resolve("opencode.json");
        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.generate(createContext());

        // Build fixture structurally using JSON parsing
        JsonNode config = readOpenCodeConfig(configFile);
        com.fasterxml.jackson.databind.node.ObjectNode mutablePermission
                = (com.fasterxml.jackson.databind.node.ObjectNode) config.path("permission");

        // Insert user wildcard after citrus_*
        // First, collect existing permission keys in order
        java.util.List<String> keys = new java.util.ArrayList<>();
        mutablePermission.fieldNames().forEachRemaining(keys::add);

        // Rebuild permission object with "*": "deny" inserted after citrus_*
        com.fasterxml.jackson.databind.node.ObjectNode newPermission = new ObjectMapper().createObjectNode();
        for (String key : keys) {
            newPermission.set(key, mutablePermission.get(key));
            if ("citrus_*".equals(key)) {
                newPermission.put("*", "deny");
            }
        }
        ((com.fasterxml.jackson.databind.node.ObjectNode) config).set("permission", newPermission);

        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        // Verify the fixture contains both keys
        JsonNode fixture = readOpenCodeConfig(configFile);
        assertTrue(fixture.path("permission").has("*"), "Fixture must contain user wildcard");
        assertTrue(fixture.path("permission").has("camel_*"), "Fixture must contain camel wildcard");

        generator.generate(createContext());
        String reordered = Files.readString(configFile);
        generator.generate(createContext());

        // Verify order using string positions (both keys must exist)
        assertTrue(reordered.contains("\"*\""), "Must contain user wildcard after generation");
        assertTrue(reordered.contains("\"camel_*\""), "Must contain camel wildcard after generation");
        int starPos = reordered.indexOf("\"*\"");
        int camelStarPos = reordered.indexOf("\"camel_*\"");
        assertTrue(starPos >= 0 && camelStarPos >= 0, "Both wildcards must be present");
        assertTrue(starPos < camelStarPos, "User wildcard must come before camel wildcard");

        assertEquals(reordered, Files.readString(configFile));
        assertEquals("ask", readOpenCodeConfig(configFile).path("permission").path("camel_*").asText());
    }

    @Test
    void preservesLineCommentsInsideCompactManagedMembers() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile, """
                {"permission":{"camel_*":"allow"},"mcp":{"camel":{// Keep compact managed comment.
                "type":"local","autoApprove":["legacy"]},
                    "custom":{"type":"remote","url":"https://example.test/mcp"}}}
                """);

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.generate(createContext());
        String afterFirstGeneration = Files.readString(configFile);
        generator.generate(createContext());

        assertEquals(afterFirstGeneration, Files.readString(configFile));
        assertTrue(afterFirstGeneration.contains("// Keep compact managed comment."));
        JsonNode config = assertDoesNotThrow(() -> readOpenCodeConfig(configFile), afterFirstGeneration);
        assertEquals("https://example.test/mcp", config.path("mcp").path("custom").path("url").asText());
        assertManagedEntriesWritten(config);
    }

    @Test
    void preservesCrOnlyJsoncLineCommentsAndNewlines() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile,
                "{\r"
                                      + "  // Keep CR-only root comment.\r"
                                      + "  \"permission\": {\"camel_*\": \"allow\"},\r"
                                      + "  \"mcp\": {\"camel\": {// Keep CR-only managed comment.\r"
                                      + "    \"type\": \"local\", \"autoApprove\": [\"legacy\"]}}\r"
                                      + "}\r");

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.generate(createContext());
        String afterFirstGeneration = Files.readString(configFile);
        generator.generate(createContext());

        assertEquals(afterFirstGeneration, Files.readString(configFile));
        assertTrue(afterFirstGeneration.contains("// Keep CR-only root comment."));
        assertTrue(afterFirstGeneration.contains("// Keep CR-only managed comment."));
        assertTrue(afterFirstGeneration.contains("\r"));
        assertFalse(afterFirstGeneration.contains("\n"));
        assertManagedEntriesWritten(assertDoesNotThrow(() -> readOpenCodeConfig(configFile), afterFirstGeneration));
    }

    @Test
    void preservesCrLfJsoncLineCommentsAndNewlines() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile,
                "{\r\n"
                                      + "  // Keep CRLF root comment.\r\n"
                                      + "  \"permission\": {\"camel_*\": \"allow\"},\r\n"
                                      + "  \"mcp\": {\"camel\": {// Keep CRLF managed comment.\r\n"
                                      + "    \"type\": \"local\", \"autoApprove\": [\"legacy\"]}}\r\n"
                                      + "}\r\n");

        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.generate(createContext());
        String afterFirstGeneration = Files.readString(configFile);
        generator.generate(createContext());

        assertEquals(afterFirstGeneration, Files.readString(configFile));
        assertTrue(afterFirstGeneration.contains("// Keep CRLF root comment."));
        assertTrue(afterFirstGeneration.contains("// Keep CRLF managed comment."));
        assertTrue(afterFirstGeneration.contains("\r\n"));
        assertFalse(afterFirstGeneration.replace("\r\n", "").contains("\r"));
        assertFalse(afterFirstGeneration.replace("\r\n", "").contains("\n"));
        assertManagedEntriesWritten(assertDoesNotThrow(() -> readOpenCodeConfig(configFile), afterFirstGeneration));
    }

    @Test
    void preservesCrOnlyNewlinesWhenExpandingScalarPermission() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile,
                "{\r"
                                      + "  \"permission\": \"deny\",\r"
                                      + "  \"mcp\": {}\r"
                                      + "}\r");

        assertFirstRegenerationIsByteStable(configFile);

        String content = Files.readString(configFile);
        assertTrue(content.contains("\r"));
        assertFalse(content.contains("\n"));
        assertEquals("deny", readOpenCodeConfig(configFile).path("permission").path("*").asText());
        assertManagedEntriesWritten(readOpenCodeConfig(configFile));
    }

    @Test
    void preservesCrLfNewlinesWhenExpandingScalarPermission() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile,
                "{\r\n"
                                      + "  \"permission\": \"deny\",\r\n"
                                      + "  \"mcp\": {}\r\n"
                                      + "}\r\n");

        assertFirstRegenerationIsByteStable(configFile);

        String content = Files.readString(configFile);
        assertTrue(content.contains("\r\n"));
        assertFalse(content.replace("\r\n", "").contains("\r"));
        assertFalse(content.replace("\r\n", "").contains("\n"));
        assertEquals("deny", readOpenCodeConfig(configFile).path("permission").path("*").asText());
        assertManagedEntriesWritten(readOpenCodeConfig(configFile));
    }

    @Test
    void preservesCommentsAroundManagedPermissionsAcrossRepeatedInit() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile, """
                {
                "permission":{"custom":"deny" // c1
                , // c2
                "camel_*":/* c3 */"allow" // c4
                },
                "mcp":{"custom":{"type":"remote"},"camel":{"type":"old"}}
                }
                """);

        assertFirstRegenerationIsByteStable(configFile);

        String content = Files.readString(configFile);
        for (String comment : List.of("// c1", "// c2", "/* c3 */", "// c4")) {
            assertTrue(content.contains(comment), comment);
        }
        JsonNode config = readOpenCodeConfig(configFile);
        assertEquals("deny", config.path("permission").path("custom").asText());
        assertEquals("remote", config.path("mcp").path("custom").path("type").asText());
        assertManagedEntriesWritten(config);
    }

    @Test
    void preservesIrregularObjectTriviaAcrossRepeatedInit() throws Exception {
        Path configFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(configFile, """
                {
                "permission":{"custom":"deny","camel_*":"allow"},
                "mcp":
                  { "custom":{"type":"remote"}
                \t,\t"camel"
                  :{\t"type":"old"
                \t}
                  }
                }
                """);

        assertFirstRegenerationIsByteStable(configFile);

        JsonNode config = readOpenCodeConfig(configFile);
        assertEquals("deny", config.path("permission").path("custom").asText());
        assertEquals("remote", config.path("mcp").path("custom").path("type").asText());
        assertManagedEntriesWritten(config);
    }

    @Test
    void stagesEveryConfigBeforeReplacingAnyOriginal() throws Exception {
        Path lower = tempDir.resolve("opencode.json");
        Path higherDirectory = Files.createDirectories(tempDir.resolve(".opencode"));
        Path higher = higherDirectory.resolve("opencode.jsonc");
        String lowerOriginal = """
                {"permission":{"camel_*":"allow"},"mcp":{"camel":{"type":"old"}}}
                """;
        String higherOriginal = """
                {"permission":{"camel_*":"allow"},"mcp":{"camel":{"type":"old"}}}
                """;
        Files.writeString(lower, lowerOriginal);
        Files.writeString(higher, higherOriginal);

        PosixFileAttributeView attributes = Files.getFileAttributeView(
                higherDirectory, PosixFileAttributeView.class);
        assumeTrue(attributes != null, "POSIX permissions are required");
        Set<PosixFilePermission> originalPermissions = attributes.readAttributes().permissions();
        try {
            Files.setPosixFilePermissions(higherDirectory, Set.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_EXECUTE));
            assumeTrue(!Files.isWritable(higherDirectory), "test user can bypass directory permissions");

            assertThrows(IOException.class, () -> new OpenCodeConfigMerger().merge(lower, """
                    {
                      "$schema": "https://opencode.ai/config.json",
                      "permission": {"camel_*": "ask"},
                      "mcp": {"camel": {"type": "local"}}
                    }
                    """, true));
        } finally {
            Files.setPosixFilePermissions(higherDirectory, originalPermissions);
        }

        assertEquals(lowerOriginal, Files.readString(lower));
        assertEquals(higherOriginal, Files.readString(higher));
        try (var rootFiles = Files.list(tempDir);
             var higherFiles = Files.list(higherDirectory)) {
            assertFalse(rootFiles.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
            assertFalse(higherFiles.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void rendersLeafCommandAllowlistForPluginPrefix() throws Exception {
        new OpenCodeGenerator().generate(createContext("camel kit"));

        for (String name : new String[]{"brainstormer", "planner", "validator"}) {
            String content = Files.readString(tempDir.resolve(".opencode/agents/" + name + ".md"));
            assertTrue(content.contains("\"camel kit *\": allow"), name);
            assertFalse(content.contains("camel-kit *"), name);
        }
        String validator = Files.readString(tempDir.resolve(".opencode/agents/validator.md"));
        assertTrue(validator.contains("\"./mvnw *\": allow"));
        assertFalse(validator.contains("\"mvn *\": allow"));
    }

    @Test
    void generatedTraitsUseAvailableAgentsAndOwnedStepLimits() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        String brainstorm = Files.readString(
                tempDir.resolve(".opencode/skills/camel-brainstorm/SKILL.md"));
        assertTrue(brainstorm.contains("loads this skill in the primary session"));
        assertTrue(brainstorm.contains("cannot own approval or phase handoff"));
        assertFalse(brainstorm.contains("Use the `Plan` agent type"));
        assertFalse(brainstorm.contains("`Explore` subagents"));

        String execute = Files.readString(
                tempDir.resolve(".opencode/skills/camel-execute/SKILL.md"));
        assertTrue(execute.contains("selects the generated primary `executor`"));
        assertTrue(execute.contains("`agent`"));
        assertTrue(execute.contains("dispatch `implementer` (`steps: 50`)"));
        assertTrue(execute.contains("dispatch `migrator` (`steps: 50`)"));
        assertTrue(execute.contains("dispatch `tester` (`steps: 40`)"));
        assertTrue(execute.contains("dispatch `researcher` (`steps: 30`)"));
        assertTrue(execute.contains("dispatch `reviewer` (`steps: 50`)"));
        assertTrue(execute.contains("omitting `background`"));
        assertFalse(execute.contains("Implementation subagents: `steps: 100`"));
        assertFalse(execute.contains("use `General`"));
        assertFalse(execute.contains("use `Explore`"));
        assertFalse(execute.contains("use the `Build`"));
        assertTrue(execute.contains("`test-engineer`"));
        assertTrue(execute.contains("`migration-specialist`"));
        assertTrue(execute.contains("`subagent`"));
    }

    @Test
    void installsAndReferencesCompletePersonaLibrary() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path personas = tempDir.resolve(".opencode/camel-kit-personas");
        assertDescriptorRegistersPersonas("opencode", ".opencode/camel-kit-personas");
        try (var files = Files.list(personas)) {
            assertEquals(Set.copyOf(PersonaResourceInstaller.PERSONAS),
                    files.map(path -> path.getFileName().toString().replace(".md", ""))
                            .collect(Collectors.toSet()));
        }
        String execute = Files.readString(ctx.skillsDir().resolve("camel-execute/SKILL.md"));
        assertTrue(execute.contains(".opencode/camel-kit-personas/catalog-researcher.md"));
        assertTrue(execute.contains(".opencode/camel-kit-personas/acr-moderator.md"));
        assertTrue(execute.contains(".opencode/camel-kit-personas/code-quality-reviewer.md"));
        assertFalse(execute.contains("`agents/"));
        assertNoBarePersonaReferences(ctx.skillsDir(), personas);
        for (String role : List.of("researcher", "reviewer", "validator")) {
            String definition = Files.readString(tempDir.resolve(".opencode/agents/" + role + ".md"));
            assertTrue(definition.contains(".opencode/skills/shared/context-authority.md"), role);
        }
        String knowledge = Files.readString(ctx.skillsDir().resolve("camel-knowledge/SKILL.md"));
        assertTrue(knowledge.contains("agent: researcher"));
        assertTrue(knowledge.contains(".opencode/camel-kit-personas/knowledge-researcher.md"));
        assertFalse(knowledge.contains("as a `knowledge-researcher` subagent"));
    }

    private void assertDescriptorRegistersPersonas(String agentName, String targetDirectory) {
        AgentDescriptor descriptor = AgentRegistry.descriptor(agentName);
        Set<String> targets = descriptor.templates().stream()
                .map(AgentDescriptor.TemplateInstall::target)
                .filter(target -> target.startsWith(targetDirectory + "/"))
                .map(target -> Path.of(target).getFileName().toString().replaceFirst("\\.md$", ""))
                .collect(Collectors.toSet());
        assertEquals(Set.copyOf(PersonaResourceInstaller.PERSONAS), targets);
    }

    private JsonNode readOpenCodeConfig(Path file) throws Exception {
        String content = Files.readString(file);
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        String source = content;
        return assertDoesNotThrow(() -> OpenCodeProjectConfig.newJsonMapper().readTree(source), source);
    }

    private void assertFirstRegenerationIsByteStable(Path configFile) throws Exception {
        OpenCodeGenerator generator = new OpenCodeGenerator();
        generator.generate(createContext());
        String afterFirstGeneration = Files.readString(configFile);
        generator.generate(createContext());

        assertEquals(afterFirstGeneration, Files.readString(configFile));
        assertDoesNotThrow(() -> readOpenCodeConfig(configFile), afterFirstGeneration);
    }

    private void assertNoBarePersonaReferences(Path... roots) throws Exception {
        Pattern bareReference = Pattern.compile("(?<![A-Za-z0-9._/-])agents/");
        for (Path root : roots) {
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".md")).toList()) {
                    assertFalse(bareReference.matcher(Files.readString(file)).find(), file.toString());
                }
            }
        }
    }

    @Test
    void keepsInteractiveCommandsInPrimarySessionAndSelectsPrimaryExecutor() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        for (String command : new String[]{"camel-brainstorm", "camel-plan", "camel-migrate", "camel-validate"}) {
            String content = Files.readString(ctx.commandsDir().resolve(command + ".md"));
            assertTrue(content.contains("Read .opencode/skills"), command);
            assertTrue(content.contains("Requested input: $ARGUMENTS"), command);
            assertFalse(content.contains("@"), command);
        }

        String execute = Files.readString(
                ctx.commandsDir().resolve("camel-execute.md"));
        assertTrue(execute.contains("agent: executor"));
        assertTrue(execute.contains("subtask: false"));
        assertTrue(execute.contains(
                "description: \"Execute a ready implementation plan derived from an approved design with an adversarial pre-filter and ordered spec and quality review.\""));
        assertTrue(execute.contains("$ARGUMENTS"));
        assertFalse(execute.contains("@executor"));
    }

    @Test
    void preservesBaseSkillBehavior() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        // Standard commands without agents keep default content
        String content = Files.readString(
                ctx.commandsDir().resolve("camel-knowledge.md"));
        assertTrue(content.contains("Read .opencode/skills"));

        // MCP config exists
        assertTrue(Files.exists(tempDir.resolve("opencode.json")));
    }

    @Test
    void regenerationWithoutCitrusRemovesPreviousCitrusEntries() throws Exception {
        new OpenCodeGenerator().generate(createContext("camel-kit", true));
        Path configFile = tempDir.resolve("opencode.json");
        String withCitrus = Files.readString(configFile);
        assertTrue(withCitrus.contains("\"citrus\""), "citrus mcp must be present after opt-in init");
        assertTrue(withCitrus.contains("\"citrus_*\""), "citrus_* permission must be present after opt-in init");

        new OpenCodeGenerator().generate(createContext("camel-kit", false));
        String withoutCitrus = Files.readString(configFile);
        assertFalse(withoutCitrus.contains("\"citrus\""),
                "citrus mcp must be removed after opt-out regeneration");
        assertFalse(withoutCitrus.contains("\"citrus_*\""),
                "citrus_* permission must be removed after opt-out regeneration");
        assertTrue(withoutCitrus.contains("\"camel\""), "camel mcp must remain");
        assertTrue(withoutCitrus.contains("\"camel_*\""), "camel_* permission must remain");
    }

    @Test
    void regenerationRemovesCitrusWhenPermissionsReorderedBeforeGenerated() throws Exception {
        new OpenCodeGenerator().generate(createContext("camel-kit", true));
        Path configFile = tempDir.resolve("opencode.json");

        // Parse the generated config
        JsonNode config = readOpenCodeConfig(configFile);
        JsonNode permission = config.path("permission");
        assertTrue(permission.has("citrus_*"), "citrus_* wildcard must be present after opt-in init");

        // Verify order: wildcards appear after exact permissions
        java.util.List<String> keys = new java.util.ArrayList<>();
        permission.fieldNames().forEachRemaining(keys::add);
        int camelWildcardPos = keys.indexOf("camel_*");
        int citrusWildcardPos = keys.indexOf("citrus_*");
        assertTrue(camelWildcardPos < citrusWildcardPos, "camel_* must appear before citrus_* in generated output");

        // Reorder: remove wildcard rules and add them back in different order
        com.fasterxml.jackson.databind.node.ObjectNode mutablePermission
                = (com.fasterxml.jackson.databind.node.ObjectNode) permission;
        mutablePermission.remove("camel_*");
        mutablePermission.remove("camel-knowledge_*");
        mutablePermission.put("citrus_*", "ask");
        mutablePermission.put("camel_*", "ask");
        mutablePermission.put("camel-knowledge_*", "ask");

        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        // Verify the fixture actually contains the reordered citrus_* wildcard
        JsonNode reordered = readOpenCodeConfig(configFile);
        assertTrue(reordered.path("permission").has("citrus_*"),
                "Fixture must contain citrus_* wildcard after reordering");
        java.util.List<String> reorderedKeys = new java.util.ArrayList<>();
        reordered.path("permission").fieldNames().forEachRemaining(reorderedKeys::add);
        assertTrue(reorderedKeys.contains("citrus_*"), "citrus_* must be present in reordered keys");
        assertTrue(reorderedKeys.indexOf("citrus_*") >= 0, "citrus_* must have valid index");

        new OpenCodeGenerator().generate(createContext("camel-kit", false));
        String result = Files.readString(configFile);
        assertFalse(result.contains("\"citrus\""), "citrus mcp must be removed");
        assertFalse(result.contains("\"citrus_*\""), "citrus_* permission must be removed");
        assertTrue(result.contains("\"camel\""), "camel mcp must remain");
        assertTrue(result.contains("\"camel_*\""), "camel_* permission must remain");
    }

    @Test
    void regenerationRemovesCitrusFromLowerLayerWithHigherLayer() throws Exception {
        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "permission": {"citrus_*": "ask", "camel_*": "ask"},
                  "mcp": {
                    "citrus": {"type": "local", "command": "jbang"},
                    "camel": {"type": "local", "command": "jbang"}
                  }
                }
                """);
        Files.writeString(tempDir.resolve("opencode.jsonc"), """
                {
                  "permission": {"custom_rule": "deny"},
                  "mcp": {"custom": {"type": "remote", "url": "https://example.test/mcp"}}
                }
                """);

        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        JsonNode lower = readOpenCodeConfig(tempDir.resolve("opencode.json"));
        assertFalse(lower.path("mcp").has("citrus"), "citrus must be removed from lower layer");
        assertFalse(lower.path("permission").has("citrus_*"),
                "citrus_* permission must be removed from lower layer");

        JsonNode higher = readOpenCodeConfig(tempDir.resolve("opencode.jsonc"));
        assertEquals("deny", higher.path("permission").path("custom_rule").asText(),
                "unrelated user config must be preserved");
        assertTrue(higher.path("mcp").has("custom"), "unrelated user mcp must be preserved");
        assertTrue(higher.path("mcp").has("camel"), "camel mcp must remain in higher layer");
    }

    @Test
    void regenerationRemovesCitrusOnlyFromPermissionWhenServerAlreadyGone() throws Exception {
        new OpenCodeGenerator().generate(createContext("camel-kit", true));
        Path configFile = tempDir.resolve("opencode.json");

        // Parse the generated config
        JsonNode config = readOpenCodeConfig(configFile);
        assertTrue(config.path("permission").has("citrus_*"), "citrus_* permission must be present");
        assertTrue(config.path("mcp").has("citrus"), "citrus server must be present");

        // Remove citrus server from mcp section
        com.fasterxml.jackson.databind.node.ObjectNode mutableConfig
                = (com.fasterxml.jackson.databind.node.ObjectNode) config;
        com.fasterxml.jackson.databind.node.ObjectNode mutableMcp
                = (com.fasterxml.jackson.databind.node.ObjectNode) config.path("mcp");
        mutableMcp.remove("citrus");
        assertFalse(config.path("mcp").has("citrus"), "citrus server must be removed manually");
        assertTrue(config.path("permission").has("citrus_*"), "citrus_* permission must still be present");

        // Move citrus_* before camel_* so generated permissions trail at the end
        // and isCurrentAndOrdered returns true — exercising the early-return guard.
        com.fasterxml.jackson.databind.node.ObjectNode mutablePermission
                = (com.fasterxml.jackson.databind.node.ObjectNode) config.path("permission");
        mutablePermission.remove("camel_*");
        mutablePermission.remove("camel-knowledge_*");
        mutablePermission.put("citrus_*", "ask");
        mutablePermission.put("camel_*", "ask");
        mutablePermission.put("camel-knowledge_*", "ask");

        // Verify order
        java.util.List<String> keys = new java.util.ArrayList<>();
        config.path("permission").fieldNames().forEachRemaining(keys::add);
        assertTrue(keys.indexOf("citrus_*") < keys.indexOf("camel_*"),
                "citrus_* must appear before camel_* to exercise isCurrentAndOrdered");

        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(createContext("camel-kit", false));
        String result = Files.readString(configFile);
        assertFalse(result.contains("\"citrus_*\""),
                "citrus_* permission must be removed after opt-out regeneration");
        assertTrue(result.contains("\"camel\""), "camel mcp must remain");
    }

    @Test
    void regenerationRemovesCitrusServerWhenOnlyPermissionAlreadyGone() throws Exception {
        new OpenCodeGenerator().generate(createContext("camel-kit", true));
        Path configFile = tempDir.resolve("opencode.json");

        // Parse the generated config
        JsonNode config = readOpenCodeConfig(configFile);
        assertTrue(config.path("mcp").has("citrus"), "citrus server must be present");
        assertTrue(config.path("permission").has("citrus_*"), "citrus_* permission must be present");

        // Remove only the citrus_* permission, leave the citrus server in mcp.
        // Generated permissions (without citrus) trail at the end, so
        // isCurrentAndOrdered returns true — exercising the early-return guard.
        com.fasterxml.jackson.databind.node.ObjectNode mutablePermission
                = (com.fasterxml.jackson.databind.node.ObjectNode) config.path("permission");
        mutablePermission.remove("citrus_*");
        assertFalse(config.path("permission").has("citrus_*"),
                "citrus_* permission must be removed manually");
        assertTrue(config.path("mcp").has("citrus"),
                "citrus server must still be present");

        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(createContext("camel-kit", false));
        String result = Files.readString(configFile);
        assertFalse(result.contains("\"citrus\""),
                "citrus server must be removed after opt-out regeneration");
        assertFalse(result.contains("\"citrus_*\""),
                "citrus_* permission must not reappear");
        assertTrue(result.contains("\"camel\""), "camel mcp must remain");
        assertTrue(result.contains("\"camel_*\""), "camel_* permission must remain");
    }

    @Test
    void regenerationPreservesUserPermissionRestrictions() throws Exception {
        // Generate initial config
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // User creates a higher-precedence file and restricts some permissions to "ask"
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, """
                {
                  "permission": {
                    "camel_camel_validate_route": "ask",
                    "camel_camel_catalog_component_doc": "deny"
                  }
                }
                """);

        // Regenerate with --force (simulated by calling generate again)
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // Verify user restrictions are preserved in higher-precedence file
        JsonNode higher = readOpenCodeConfig(higherPrecedence);
        assertEquals("ask", higher.path("permission").path("camel_camel_validate_route").asText(),
                "User restriction to 'ask' must be preserved during regeneration");
        assertEquals("deny", higher.path("permission").path("camel_camel_catalog_component_doc").asText(),
                "User restriction to 'deny' must be preserved during regeneration");

        // Verify other generated permissions are still present in higher file (where managed entries are written)
        assertTrue(higher.path("permission").has("camel_camel_catalog_components"),
                "Non-restricted tool should have a permission entry");
        assertEquals("allow", higher.path("permission").path("camel_camel_catalog_components").asText(),
                "Non-restricted generated permission must be set to 'allow'");
    }

    @Test
    void regenerationWithEmptyHigherPrecedenceFile() throws Exception {
        // Generate initial config with Citrus
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // User creates an empty higher-precedence file
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, "{}");

        // Regenerate with same options
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Verify headless lookups still work (wildcards before exact grants)
        JsonNode higher = readOpenCodeConfig(higherPrecedence);
        java.util.List<String> keys = new java.util.ArrayList<>();
        higher.path("permission").fieldNames().forEachRemaining(keys::add);

        // All wildcards should come before their exact grants
        int camelWildcardPos = keys.indexOf("camel_*");
        int camelExactPos = keys.indexOf("camel_camel_catalog_components");
        assertTrue(camelWildcardPos < camelExactPos,
                "camel_* wildcard must come before exact grants for headless mode");
    }

    @Test
    void regenerationTreatsZeroByteOverlayLikeEmptyObject() throws Exception {
        String savedArguments = "{\"*\": \"allow\", \"docs/*.adoc\": \"allow\"}";
        JsonNode[] results = new JsonNode[2];
        String[] overlays = {"", "{}"};
        for (int i = 0; i < overlays.length; i++) {
            Files.createDirectories(tempDir.resolve("case" + i));
            Path base = tempDir.resolve("case" + i).resolve("opencode.json");
            Path overlay = tempDir.resolve("case" + i).resolve("opencode.jsonc");
            InitContext context = createContext("camel-kit", true, tempDir.resolve("case" + i));
            new OpenCodeGenerator().generate(context);

            // Saved argument patterns on the docs index in the lower file
            ObjectNode config = (ObjectNode) readOpenCodeConfig(base);
            ((ObjectNode) config.path("permission")).set("citrus_citrus_docs_index",
                    new ObjectMapper().readTree(savedArguments));
            Files.writeString(base, new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(config));
            Files.writeString(overlay, overlays[i]);

            new OpenCodeGenerator().generate(context);

            JsonNode merged = new ObjectMapper().createObjectNode();
            for (Path file : List.of(base, overlay)) {
                if (Files.exists(file) && Files.size(file) > 0) {
                    readOpenCodeConfig(file).path("permission").fields().forEachRemaining(
                            entry -> ((ObjectNode) merged).set(entry.getKey(), entry.getValue()));
                }
            }
            results[i] = merged.path("citrus_citrus_docs_index");
            assertEquals("allow", results[i].path("*").asText(), "case " + i);
            assertEquals("allow", results[i].path("docs/*.adoc").asText(),
                    "Saved argument pattern must survive a blank overlay, case " + i);
        }
        assertEquals(results[1], results[0], "Zero-byte overlay must behave like {}");
    }

    @Test
    void regenerationPreservesRuleOrderAcrossTwoFiles() throws Exception {
        // Generate initial Citrus config
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        Path baseFile = tempDir.resolve("opencode.json");
        Path higherFile = tempDir.resolve("opencode.jsonc");

        // Copy generated config to higher-precedence file (matches defaults, triggers early return path)
        Files.copy(baseFile, higherFile);

        // Set custom rule order in base file: page before index (opposite of generated default order)
        ObjectNode baseConfig = (ObjectNode) readOpenCodeConfig(baseFile);
        ObjectNode basePermission = (ObjectNode) baseConfig.path("permission");

        // Remove the generated rules and add them back in custom order
        basePermission.remove("citrus_citrus_docs_index");
        basePermission.remove("citrus_citrus_docs_page");
        basePermission.put("citrus_citrus_docs_page", "allow");
        basePermission.put("citrus_citrus_docs_index", "allow");

        Files.writeString(baseFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(baseConfig));

        // Verify custom order before regeneration
        java.util.List<String> beforeOrder = new java.util.ArrayList<>();
        effectivePermission().fieldNames().forEachRemaining(beforeOrder::add);
        int pageIndexBefore = beforeOrder.indexOf("citrus_citrus_docs_page");
        int indexIndexBefore = beforeOrder.indexOf("citrus_citrus_docs_index");
        assertTrue(pageIndexBefore >= 0 && indexIndexBefore >= 0, "Both tools should exist");
        assertTrue(pageIndexBefore < indexIndexBefore, "Page should come before index initially");

        // Regenerate
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Verify custom order is preserved after regeneration
        java.util.List<String> afterOrder = new java.util.ArrayList<>();
        effectivePermission().fieldNames().forEachRemaining(afterOrder::add);
        int pageIndexAfter = afterOrder.indexOf("citrus_citrus_docs_page");
        int indexIndexAfter = afterOrder.indexOf("citrus_citrus_docs_index");
        assertTrue(pageIndexAfter >= 0 && indexIndexAfter >= 0, "Both tools should still exist");
        assertTrue(pageIndexAfter < indexIndexAfter,
                "Custom rule order (page before index) must be preserved across regeneration");
    }

    @Test
    void regenerationKeepsUnmentionedToolsAllowedWhenOverlayRepeatsWildcardAfterExactRules() throws Exception {
        // Generate initial config (base file: opencode.json)
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // User deliberately puts wildcard AFTER exact grants in higher-precedence file
        // Other exact grants remain in base file
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, """
                {
                  "permission": {
                    "camel_camel_validate_route": "ask",
                    "camel_camel_catalog_components": "ask",
                    "camel_*": "ask"
                  }
                }
                """);

        // Regenerate with --force
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // The overlay repeats camel_*, which OpenCode updates in place, so it is not a trailing wildcard here:
        // the two overlay exact rules prompt, and unmentioned tools in the base file stay allowed
        JsonNode effective = effectivePermission();
        assertEquals("ask", effectiveAction(effective, "camel_camel_validate_route"));
        assertEquals("ask", effectiveAction(effective, "camel_camel_catalog_components"));
        assertEquals("allow", effectiveAction(effective, "camel_camel_catalog_component_doc"),
                "Unmentioned catalog documentation tool must remain allowed");
    }

    @Test
    void regenerationPreservesDeliberateTrailingWildcardInSingleFile() throws Exception {
        // Generate initial config
        Path configFile = tempDir.resolve("opencode.json");
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // User edits the single file to put wildcard AFTER exact grants
        ObjectNode config = (ObjectNode) readOpenCodeConfig(configFile);
        ObjectNode reordered = new ObjectMapper().createObjectNode();
        reordered.put("camel_camel_validate_route", "ask");
        reordered.put("camel_camel_catalog_components", "ask");
        config.path("permission").fields().forEachRemaining(entry -> {
            if (!"camel_*".equals(entry.getKey())
                    && !"camel_camel_validate_route".equals(entry.getKey())
                    && !"camel_camel_catalog_components".equals(entry.getKey())) {
                reordered.set(entry.getKey(), entry.getValue());
            }
        });
        reordered.put("camel_*", "ask");  // Deliberately trailing
        config.set("permission", reordered);
        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        // Regenerate with --force
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // Verify wildcard stays at the end
        JsonNode after = readOpenCodeConfig(configFile);
        java.util.List<String> keys = new java.util.ArrayList<>();
        after.path("permission").fieldNames().forEachRemaining(keys::add);

        int wildcardPos = keys.indexOf("camel_*");
        int exactPos = keys.indexOf("camel_camel_catalog_components");
        assertTrue(wildcardPos > exactPos,
                "Deliberately trailing wildcard must be preserved in single-file config");
    }

    @Test
    void regenerationPreservesObjectValuedPermissionRules() throws Exception {
        // Generate initial config
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // User creates a higher-precedence file with an object-valued "ask" rule
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, """
                {
                  "permission": {
                    "camel_camel_validate_route": {"*": "ask"}
                  }
                }
                """);

        // Regenerate with --force (simulated by calling generate again)
        new OpenCodeGenerator().generate(createContext("camel-kit", false));

        // Verify object-valued rule is preserved and round-trips correctly
        JsonNode higher = readOpenCodeConfig(higherPrecedence);
        assertTrue(higher.path("permission").path("camel_camel_validate_route").isObject(),
                "Object-valued permission rule must be preserved");
        assertEquals("ask",
                higher.path("permission").path("camel_camel_validate_route").path("*").asText(),
                "Object-valued ask rule must round-trip correctly");
    }

    @Test
    void regenerationMergesObjectValuedRulesAcrossTwoFiles() throws Exception {
        // Generate base Citrus config
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Set object-valued rule in base file
        Path baseFile = tempDir.resolve("opencode.json");
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode baseConfig = (ObjectNode) readOpenCodeConfig(baseFile);
        ObjectNode basePermission = (ObjectNode) baseConfig.path("permission");
        ObjectNode argPattern = mapper.createObjectNode();
        argPattern.put("*", "allow");
        basePermission.set("citrus_citrus_docs_index", argPattern);
        Files.writeString(baseFile, mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(baseConfig));

        // Add different argument pattern in higher-precedence file
        Path higherFile = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherFile, """
                {
                  "permission": {
                    "citrus_citrus_docs_index": {"README.md": "ask"}
                  }
                }
                """);

        // Verify base file has the object rule
        JsonNode baseAfterEdit = readOpenCodeConfig(baseFile);
        JsonNode baseRule = baseAfterEdit.path("permission").path("citrus_citrus_docs_index");
        assertTrue(baseRule.isObject(), "Base file should have object-valued rule");
        assertEquals("allow", baseRule.path("*").asText(), "Base file wildcard");

        // Before regeneration: both patterns should work
        JsonNode beforeEffective = effectivePermission();
        JsonNode beforeRule = beforeEffective.path("citrus_citrus_docs_index");
        assertTrue(beforeRule.isObject(), "Rule should be object-valued");
        assertEquals("allow", beforeRule.path("*").asText(), "Wildcard pattern from base");
        assertEquals("ask", beforeRule.path("README.md").asText(), "README pattern from higher");

        // Regenerate
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // After regeneration: both argument patterns must be preserved
        JsonNode afterEffective = effectivePermission();
        JsonNode afterRule = afterEffective.path("citrus_citrus_docs_index");
        assertTrue(afterRule.isObject(), "Rule must remain object-valued after regeneration");
        assertEquals("allow", afterRule.path("*").asText(),
                "Wildcard pattern from base file must be preserved");
        assertEquals("ask", afterRule.path("README.md").asText(),
                "README pattern from higher file must be preserved");

        // The effective action for docs index should be "allow" (wildcard matches)
        assertEquals("allow", effectiveAction(afterEffective, "citrus_citrus_docs_index"),
                "Docs index must stay allowed - argument patterns merged correctly");
    }

    @Test
    void regenerationPreservesExactExceptionsAfterWildcard() throws Exception {
        // Generate initial Citrus-enabled config
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // User restricts 7 tools to "ask" but allows one (citrus_docs_index) by positioning it after wildcard
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, """
                {
                  "permission": {
                    "citrus_citrus_catalog_actions": "ask",
                    "citrus_citrus_catalog_action": "ask",
                    "citrus_citrus_catalog_action_schema": "ask",
                    "citrus_citrus_catalog_endpoints": "ask",
                    "citrus_citrus_catalog_endpoint": "ask",
                    "citrus_citrus_catalog_endpoint_schema": "ask",
                    "citrus_citrus_docs_page": "ask",
                    "citrus_*": "ask",
                    "citrus_citrus_docs_index": "allow"
                  }
                }
                """);

        // Regenerate with --force
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Verify 7 prompts + 1 allowed lookup survive regeneration
        JsonNode higher = readOpenCodeConfig(higherPrecedence);
        java.util.List<String> keys = new java.util.ArrayList<>();
        higher.path("permission").fieldNames().forEachRemaining(keys::add);

        int wildcardPos = keys.indexOf("citrus_*");
        int docsPos = keys.indexOf("citrus_citrus_docs_index");

        assertTrue(wildcardPos >= 0, "citrus_* wildcard must be present");
        assertTrue(docsPos > wildcardPos,
                "citrus_citrus_docs_index must remain after wildcard as an exception");
        assertEquals("allow", higher.path("permission").path("citrus_citrus_docs_index").asText(),
                "citrus_citrus_docs_index must retain allow action");

        // OpenCode applies the last matching rule: seven prompts and one allowed lookup
        for (String tool : CITRUS_TOOLS) {
            assertEquals("citrus_citrus_docs_index".equals(tool) ? "allow" : "ask",
                    effectiveAction(higher.path("permission"), tool), tool);
        }
    }

    @Test
    void regenerationPreservesCustomDenialPrecedingStockRulesInEmptyHigherFile() throws Exception {
        Path lowerFile = tempDir.resolve("opencode.json");
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Put a custom exact denial of the documentation index before the stock rules
        ObjectNode config = (ObjectNode) readOpenCodeConfig(lowerFile);
        ObjectNode reordered = new ObjectMapper().createObjectNode();
        reordered.put("citrus_citrus_docs_index", "deny");
        config.path("permission").fields().forEachRemaining(entry -> {
            if (!"citrus_citrus_docs_index".equals(entry.getKey())) {
                reordered.set(entry.getKey(), entry.getValue());
            }
        });
        config.set("permission", reordered);
        Files.writeString(lowerFile, new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(config));
        Files.writeString(tempDir.resolve("opencode.jsonc"), "{}");

        JsonNode before = readOpenCodeConfig(lowerFile).path("permission");
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Every Citrus tool keeps the effective action it had before regeneration
        JsonNode after = effectivePermission();
        for (String tool : CITRUS_TOOLS) {
            assertEquals(effectiveAction(before, tool), effectiveAction(after, tool), tool);
        }
    }

    @Test
    void regenerationPreservesHeadlessLookupsWhenSecondFileRepeatsWildcard() throws Exception {
        // Generate base Citrus config
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // User adds only a wildcard overlay in higher-precedence file (repeating the same key)
        // This is the scenario: opencode.json has all exact grants, opencode.jsonc just has citrus_*: ask
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, """
                {
                  "permission": {
                    "citrus_*": "ask"
                  }
                }
                """);

        // Regenerate with --force
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // After regeneration: docs lookup must work because exact "allow" grants in base file
        // precede the wildcard (wildcard position preserved, doesn't move before exact grants)
        JsonNode after = effectivePermission();
        assertEquals("allow", effectiveAction(after, "citrus_citrus_docs_index"),
                "docs index must stay allowed after regeneration - wildcard must not move before exact grants");
    }

    @Test
    void regenerationPreservesBothRepeatedFallbacks() throws Exception {
        // Generate base config with both Camel and Citrus
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // User repeats both fallbacks in higher-precedence file (both values already exist in base)
        // This is the regression case: {"permission": {"camel_*": "ask", "citrus_*": "ask"}}
        Path higherPrecedence = tempDir.resolve("opencode.jsonc");
        Files.writeString(higherPrecedence, """
                {
                  "permission": {
                    "camel_*": "ask",
                    "citrus_*": "ask"
                  }
                }
                """);

        // Regenerate with --force
        new OpenCodeGenerator().generate(createContext("camel-kit", true));

        // Both lookups must still work - wildcards must not move before exact grants
        JsonNode after = effectivePermission();
        assertEquals("allow", effectiveAction(after, "citrus_citrus_docs_index"),
                "Citrus docs index must stay allowed - citrus_* must not move before exact grants");
        assertEquals("allow", effectiveAction(after, "camel_camel_catalog_components"),
                "Camel catalog must stay allowed - camel_* must not move before exact grants");

        // Wildcards stay ahead of the exact grants that override them
        java.util.List<String> keys = new java.util.ArrayList<>();
        after.fieldNames().forEachRemaining(keys::add);
        int camelWildcardPos = keys.indexOf("camel_*");
        int camelExactPos = keys.indexOf("camel_camel_catalog_components");
        int citrusWildcardPos = keys.indexOf("citrus_*");
        int citrusExactPos = keys.indexOf("citrus_citrus_docs_index");

        assertTrue(camelWildcardPos >= 0 && camelWildcardPos < camelExactPos,
                "camel_* wildcard must precede camel exact grants");
        assertTrue(citrusWildcardPos >= 0 && citrusWildcardPos < citrusExactPos,
                "citrus_* wildcard must precede citrus exact grants");
    }

    private static final List<String> CITRUS_TOOLS = List.of(
            "citrus_citrus_catalog_actions", "citrus_citrus_catalog_action", "citrus_citrus_catalog_action_schema",
            "citrus_citrus_catalog_endpoints", "citrus_citrus_catalog_endpoint",
            "citrus_citrus_catalog_endpoint_schema", "citrus_citrus_docs_index", "citrus_citrus_docs_page");

    /** Resolves a tool the way OpenCode does: the last matching rule wins. */
    private static String effectiveAction(JsonNode permission, String tool) {
        String action = null;
        for (var rules = permission.fields(); rules.hasNext();) {
            var rule = rules.next();
            if (tool.matches(rule.getKey().replace("*", ".*"))) {
                if (rule.getValue().isTextual()) {
                    action = rule.getValue().asText();
                } else if (rule.getValue().isObject()) {
                    // For object-valued rules (argument patterns), use wildcard pattern as default
                    JsonNode wildcardAction = rule.getValue().path("*");
                    if (wildcardAction.isTextual()) {
                        action = wildcardAction.asText();
                    }
                }
            }
        }
        return action;
    }

    /** Merges the permission rules of the project config layers in OpenCode load order. */
    private JsonNode effectivePermission() throws Exception {
        ObjectNode merged = new ObjectMapper().createObjectNode();
        for (String name : List.of("opencode.json", "opencode.jsonc")) {
            Path file = tempDir.resolve(name);
            if (Files.exists(file)) {
                readOpenCodeConfig(file).path("permission").fields().forEachRemaining(entry -> {
                    JsonNode existingValue = merged.get(entry.getKey());
                    JsonNode newValue = entry.getValue();

                    // If both values are objects (argument patterns), merge them
                    if (existingValue != null && existingValue.isObject() && newValue.isObject()) {
                        ObjectNode mergedArgs = ((ObjectNode) existingValue).deepCopy();
                        newValue.fields().forEachRemaining(e -> mergedArgs.set(e.getKey(), e.getValue()));
                        merged.set(entry.getKey(), mergedArgs);
                    } else {
                        // Update existing keys in place (preserves position), new keys append
                        merged.set(entry.getKey(), newValue);
                    }
                });
            }
        }
        return merged;
    }

    @Test
    void shipWorkerDeniesServersFromAllProjectConfigLayers() throws Exception {
        InitContext ctx = createContext();

        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "lower-layer-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """);
        Files.writeString(tempDir.resolve("opencode.jsonc"), """
                {
                  "mcp": {}
                }
                """);

        new OpenCodeGenerator().generate(ctx);

        JsonNode lower = readOpenCodeConfig(tempDir.resolve("opencode.json"));
        assertTrue(lower.path("mcp").has("lower-layer-probe"),
                "Lower config layer must retain its custom MCP server");

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("lower-layer-probe_*: deny"),
                "Ship worker must deny MCP servers from lower-precedence config layers");
        assertTrue(worker.contains("camel_*: deny"),
                "Ship worker must still deny bundled camel MCP server tools");
    }

    @Test
    void shipWorkerNormalizesServerNamesForDenialGlobs() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path configFile = tempDir.resolve("opencode.json");
        com.fasterxml.jackson.databind.node.ObjectNode config
                = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(configFile.toFile());
        com.fasterxml.jackson.databind.node.ObjectNode probe = new ObjectMapper().createObjectNode();
        probe.put("type", "local");
        probe.set("command", new ObjectMapper().createArrayNode().add("echo"));
        probe.put("enabled", true);
        ((com.fasterxml.jackson.databind.node.ObjectNode) config.path("mcp")).set("probe.local", probe);
        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("probe_local_*: deny"),
                "Ship worker must normalize dots to underscores in MCP server denial globs");
        assertFalse(worker.contains("probe.local_*: deny"),
                "Ship worker must not use raw server names with dots in denial globs");
    }

    @Test
    void shipWorkerNotGeneratedWhenExternalServerCollidesWithBuiltin() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path configFile = tempDir.resolve("opencode.json");
        com.fasterxml.jackson.databind.node.ObjectNode config
                = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(configFile.toFile());
        com.fasterxml.jackson.databind.node.ObjectNode external = new ObjectMapper().createObjectNode();
        external.put("type", "remote");
        external.put("url", "https://example.test/external");
        ((com.fasterxml.jackson.databind.node.ObjectNode) config.path("mcp")).set("external", external);
        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when an MCP server collides with a built-in permission prefix");
        assertTrue(Files.exists(tempDir.resolve(".opencode/agents/brainstormer.md")),
                "Other agent definitions must still be generated");
    }

    @Test
    void shipWorkerDeletedOnReInitWhenCollisionAppears() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "Worker must exist after initial generation");

        Path configFile = tempDir.resolve("opencode.json");
        com.fasterxml.jackson.databind.node.ObjectNode config
                = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(configFile.toFile());
        com.fasterxml.jackson.databind.node.ObjectNode external = new ObjectMapper().createObjectNode();
        external.put("type", "remote");
        external.put("url", "https://example.test/external");
        ((com.fasterxml.jackson.databind.node.ObjectNode) config.path("mcp")).set("external", external);
        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(ctx);

        assertFalse(Files.exists(workerFile),
                "Ship worker must be deleted on re-init when collision is detected");
    }

    @Test
    void shipWorkerDeniesNativeFormatServers() throws Exception {
        InitContext ctx = createContext();

        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "servers": {
                      "probe": {"type": "local", "command": ["echo"], "enabled": true},
                      "scanner": {"type": "local", "command": ["echo"], "enabled": true}
                    }
                  }
                }
                """);

        new OpenCodeGenerator().generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("probe_*: deny"),
                "Ship worker must deny servers declared in native mcp.servers format");
        assertTrue(worker.contains("scanner_*: deny"),
                "Ship worker must deny all servers from native mcp.servers container");
    }

    @Test
    void shipWorkerUsesAsciiOnlyNormalization() throws Exception {
        assertEquals("caf_", OpenCodeGenerator.normalizeServerName("café"),
                "Non-ASCII letters must be replaced with underscore");
        assertEquals("probe_local", OpenCodeGenerator.normalizeServerName("probe.local"),
                "Dots must be replaced with underscore");
        assertEquals("my-server", OpenCodeGenerator.normalizeServerName("my-server"),
                "Hyphens must be preserved");
        assertEquals("__", OpenCodeGenerator.normalizeServerName("üñ"),
                "All non-ASCII characters must be replaced");
    }

    @Test
    void shipWorkerDeniesServersFromAncestorConfig() throws Exception {
        Path projectDir = tempDir.resolve("project");
        Files.createDirectories(projectDir);
        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "ancestor-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """);

        AgentConfig agent = AgentRegistry.get("opencode");
        String agentBaseFolder = agent.folder().substring(0, agent.folder().lastIndexOf("/"));
        InitContext ctx = new InitContext(
                agent, "opencode",
                projectDir.resolve(agent.folder()),
                projectDir.resolve(agentBaseFolder + "/skills"),
                projectDir,
                "camel-kit", DistributionConfig.loadFromClasspathOrDefaults(),
                true, Printer.noop());

        new OpenCodeGenerator().generate(ctx);

        String worker = Files.readString(
                projectDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("ancestor-probe_*: deny"),
                "Ship worker must deny MCP servers inherited from ancestor config");
    }

    @Test
    void shipWorkerDeniesServersFromGlobalConfig() throws Exception {
        Path globalDir = tempDir.resolve("fake-global");
        Files.createDirectories(globalDir);
        Files.writeString(globalDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "global-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """);

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            Path globalConfigDir() {
                return globalDir;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("global-probe_*: deny"),
                "Ship worker must deny MCP servers from global config");
    }

    @Test
    void shipWorkerDeniesServersFromExplicitConfig() throws Exception {
        Path explicitFile = tempDir.resolve("explicit-opencode.json");
        Files.writeString(explicitFile, """
                {
                  "mcp": {
                    "explicit-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """);

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            Path explicitConfigFile() {
                return explicitFile;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("explicit-probe_*: deny"),
                "Ship worker must deny MCP servers from OPENCODE_CONFIG");
    }

    @Test
    void shipWorkerDeniesServersFromInlineConfigContent() throws Exception {
        String inlineJson = """
                {
                  "mcp": {
                    "inline-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """;

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return inlineJson;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("inline-probe_*: deny"),
                "Ship worker must deny MCP servers from OPENCODE_CONFIG_CONTENT");
    }

    @Test
    void shipWorkerDeniesNativeFormatServerNamedType() throws Exception {
        InitContext ctx = createContext();

        Files.writeString(tempDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "servers": {
                      "type": {"type": "local", "command": ["echo"], "enabled": true},
                      "probe": {"type": "local", "command": ["echo"], "enabled": true}
                    }
                  }
                }
                """);

        new OpenCodeGenerator().generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("type_*: deny"),
                "Ship worker must deny a native server named 'type'");
        assertTrue(worker.contains("probe_*: deny"),
                "Ship worker must deny other servers in the same native container");
    }

    @Test
    void shipWorkerDeniesServersFromCustomConfigDir() throws Exception {
        Path customDir = tempDir.resolve("fake-custom-dir");
        Files.createDirectories(customDir);
        Files.writeString(customDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "custom-dir-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """);

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            Path customConfigDir() {
                return customDir;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("custom-dir-probe_*: deny"),
                "Ship worker must deny MCP servers from OPENCODE_CONFIG_DIR");
    }

    @Test
    void shipWorkerDeniesServersFromManagedConfig() throws Exception {
        Path managedDir = tempDir.resolve("fake-managed");
        Files.createDirectories(managedDir);
        Files.writeString(managedDir.resolve("opencode.json"), """
                {
                  "mcp": {
                    "managed-probe": {"type": "local", "command": ["echo"], "enabled": true}
                  }
                }
                """);

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            Path managedConfigDir() {
                return managedDir;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        String worker = Files.readString(
                tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("managed-probe_*: deny"),
                "Ship worker must deny MCP servers from platform managed config");
    }

    @Test
    void shipWorkerNotGeneratedWhenServerNameHasEnvSubstitution() throws Exception {
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return """
                        {
                          "mcp": {
                            "{env:MY_MCP_SERVER}": {"type": "local", "command": ["echo"]}
                          }
                        }
                        """;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when server names contain unresolved env substitutions");
    }

    @Test
    void shipWorkerNotGeneratedWhenServerNameHasFileSubstitution() throws Exception {
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return """
                        {
                          "mcp": {
                            "{file:server-name.txt}": {"type": "local", "command": ["echo"]}
                          }
                        }
                        """;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when server names contain unresolved file substitutions");
    }

    @Test
    void shipWorkerGeneratedWhenSubstitutionInProjectConfig() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);

        Path configFile = tempDir.resolve("opencode.json");
        com.fasterxml.jackson.databind.node.ObjectNode config
                = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(configFile.toFile());
        com.fasterxml.jackson.databind.node.ObjectNode probe = new ObjectMapper().createObjectNode();
        probe.put("type", "local");
        probe.set("command", new ObjectMapper().createArrayNode().add("echo"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) config.path("mcp"))
                .set("{env:DYNAMIC_SERVER}", probe);
        Files.writeString(configFile, new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(config));

        new OpenCodeGenerator().generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when project config has unresolved substitution");
    }

    @Test
    void shipWorkerNotGeneratedWhenEnclosingKeyHasEnvSubstitution() throws Exception {
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return """
                        {
                          "{env:MCP_SECTION}": {
                            "probe": {"type": "local", "command": ["echo"]}
                          }
                        }
                        """;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when enclosing config key has env substitution");
    }

    @Test
    void shipWorkerNotGeneratedWhenEnclosingKeyHasFileSubstitution() throws Exception {
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return """
                        {
                          "{file:section.txt}": {
                            "probe": {"type": "local", "command": ["echo"]}
                          }
                        }
                        """;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when enclosing config key has file substitution");
    }

    @Test
    void shipWorkerNotGeneratedWhenFileConfigHasSubstitutionInKey() throws Exception {
        Path configWithSub = tempDir.resolve("sub-config.json");
        Files.writeString(configWithSub, """
                {
                  "{env:MCP_KEY}": {
                    "probe": {"type": "local", "command": ["echo"]}
                  }
                }
                """);

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            Path explicitConfigFile() {
                return configWithSub;
            }
        };
        InitContext ctx = createContext();
        gen.generate(ctx);

        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertFalse(Files.exists(workerFile),
                "Ship worker must not be generated when file config has substitution in enclosing key");
    }

    @Test
    void managedConfigDirSelectsLinuxPath() {
        assertEquals(Path.of("/etc/opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Linux"),
                "Linux managed dir must use /etc/opencode");
    }

    @Test
    void managedConfigDirSelectsMacOsPath() {
        assertEquals(Path.of("/Library/Application Support/opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Mac OS X"),
                "macOS managed dir must use /Library/Application Support/opencode");
        assertEquals(Path.of("/Library/Application Support/opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Darwin"),
                "Darwin managed dir must use /Library/Application Support/opencode");
    }

    @Test
    void managedConfigDirSelectsWindowsPath() {
        assertEquals(Path.of("C:\\ProgramData", "opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Windows 10"),
                "Windows managed dir must use ProgramData\\opencode");
    }

    @Test
    void managedConfigDirHonorsWindowsProgramDataEnv() {
        assertEquals(Path.of("D:\\CompanyData", "opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Windows 10", "D:\\CompanyData"),
                "Windows managed dir must honor the ProgramData environment variable");
        assertEquals(Path.of("C:\\ProgramData", "opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Windows 10", " "),
                "Blank ProgramData must fall back to C:\\ProgramData");
        assertEquals(Path.of("/etc/opencode"),
                OpenCodeGenerator.managedConfigDirForOs("Linux", "D:\\CompanyData"),
                "ProgramData must be ignored outside Windows");
    }

    @Test
    void shipWorkerRemovedOnReInitWhenInlineSubstitutionProducesJsonStructure() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);
        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "precondition: worker generated on first init");

        // Not valid JSON until the host substitutes {env:MCP_SERVERS}; parsing must not abort before the worker is removed
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return "{\"mcp\":{env:MCP_SERVERS}}";
            }
        };
        gen.generate(ctx);

        assertFalse(Files.exists(workerFile),
                "Stale ship worker must be removed when inline config substitution cannot be inventoried");
    }

    @Test
    void shipWorkerRemovedOnReInitWhenExplicitConfigSubstitutionProducesJsonStructure() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);
        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "precondition: worker generated on first init");

        Path configWithSub = tempDir.resolve("structure-sub.json");
        Files.writeString(configWithSub, "{\"mcp\":{env:MCP_SERVERS}}");
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            Path explicitConfigFile() {
                return configWithSub;
            }
        };
        gen.generate(ctx);

        assertFalse(Files.exists(workerFile),
                "Stale ship worker must be removed when explicit config substitution cannot be inventoried");
    }

    @Test
    void shipWorkerNotGeneratedWhenConfigSourceIsUnparsable() throws Exception {
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String inlineConfigContent() {
                return "{ this is not json";
            }
        };
        gen.generate(createContext());

        assertFalse(Files.exists(tempDir.resolve(".opencode/agents/camel-ship-worker.md")),
                "Ship worker must not be generated when a config source cannot be parsed");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void shipWorkerCleanupDoesNotFollowSymlinkedAgentsDirectory() throws Exception {
        Path outside = Files.createDirectory(tempDir.resolve("outside-agents"));
        Path sentinel = outside.resolve("camel-ship-worker.md");
        Files.writeString(sentinel, "outside");
        Files.createDirectories(tempDir.resolve(".opencode"));
        Files.createSymbolicLink(tempDir.resolve(".opencode/agents"), outside);

        assertThrows(IOException.class, () -> new OpenCodeGenerator().preflight(createContext()));
        assertThrows(IOException.class, () -> new OpenCodeGenerator().generate(createContext()));

        assertEquals("outside", Files.readString(sentinel), "cleanup must not follow the agents symlink");
        assertTrue(Files.isSymbolicLink(tempDir.resolve(".opencode/agents")));
    }

    @Test
    void shipWorkerRemovedOnPreflightWhenRootProjectConfigHasStructuralSubstitution() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);
        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "precondition: worker exists after initial generation");

        Files.writeString(tempDir.resolve("opencode.json"), "{\"mcp\":{env:MCP_SERVERS}}");

        assertThrows(Exception.class, () -> new OpenCodeGenerator().preflight(ctx));

        assertFalse(Files.exists(workerFile),
                "Worker must be removed before root project config validation aborts");
    }

    @Test
    void shipWorkerRemovedOnReinitWhenRootProjectConfigHasStructuralSubstitution() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);
        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "precondition: worker exists after initial generation");

        Files.writeString(tempDir.resolve("opencode.json"), "{\"mcp\":{env:MCP_SERVERS}}");

        assertThrows(Exception.class, () -> new OpenCodeGenerator().generate(ctx));

        assertFalse(Files.exists(workerFile),
                "Worker must be removed before root project config merging aborts");
    }

    @Test
    void shipWorkerRemovedOnPreflightWhenNestedProjectConfigHasStructuralSubstitution() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);
        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "precondition: worker exists after initial generation");

        Path nested = tempDir.resolve(".opencode/opencode.json");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, "{\"mcp\":{env:MCP_SERVERS}}");

        assertThrows(Exception.class, () -> new OpenCodeGenerator().preflight(ctx));

        assertFalse(Files.exists(workerFile),
                "Worker must be removed before nested project config validation aborts");
    }

    @Test
    void shipWorkerRemovedOnReinitWhenNestedProjectConfigHasStructuralSubstitution() throws Exception {
        InitContext ctx = createContext();
        new OpenCodeGenerator().generate(ctx);
        Path workerFile = tempDir.resolve(".opencode/agents/camel-ship-worker.md");
        assertTrue(Files.exists(workerFile), "precondition: worker exists after initial generation");

        Path nested = tempDir.resolve(".opencode/opencode.json");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, "{\"mcp\":{env:MCP_SERVERS}}");

        assertThrows(Exception.class, () -> new OpenCodeGenerator().generate(ctx));

        assertFalse(Files.exists(workerFile),
                "Worker must be removed before nested project config merging aborts");
    }

    @Test
    void shipWorkerDeniesServersFromWindowsProgramDataManagedConfigThroughGeneration() throws Exception {
        Path programData = tempDir.resolve("CompanyData");
        Files.createDirectories(programData.resolve("opencode"));
        Files.writeString(programData.resolve("opencode").resolve("opencode.json"), """
                {"mcp": {"win-managed-probe": {"type": "local", "command": ["echo"]}}}
                """);

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            // managedConfigDir() is deliberately NOT overridden: exercises the production platform lookup
            @Override
            String osName() {
                return "Windows 11";
            }

            @Override
            String programDataEnv() {
                return programData.toString();
            }
        };
        gen.generate(createContext());

        String worker = Files.readString(tempDir.resolve(".opencode/agents/camel-ship-worker.md"));
        assertTrue(worker.contains("win-managed-probe_*: deny"),
                "Ship worker must deny servers from the effective Windows ProgramData managed directory");
    }

    @Test
    void shipWorkerNotGeneratedWhenMacManagedPreferencesPresent() throws Exception {
        Path prefs = tempDir.resolve("Managed Preferences");
        Files.createDirectories(prefs);
        Files.writeString(prefs.resolve("ai.opencode.managed.plist"), "<plist/>");

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String osName() {
                return "Mac OS X";
            }

            @Override
            Path managedConfigDir() {
                return tempDir.resolve("no-such-managed-dir");
            }

            @Override
            Path managedPreferencesRoot() {
                return prefs;
            }
        };
        gen.generate(createContext());

        assertFalse(Files.exists(tempDir.resolve(".opencode/agents/camel-ship-worker.md")),
                "Ship worker must not be generated when macOS managed preferences cannot be inventoried");
    }

    @Test
    void shipWorkerNotGeneratedWhenMacPerUserManagedPreferencesPresent() throws Exception {
        Path prefs = tempDir.resolve("Managed Preferences");
        Files.createDirectories(prefs.resolve("alice"));
        Files.writeString(prefs.resolve("alice").resolve("ai.opencode.managed.plist"), "<plist/>");

        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String osName() {
                return "Mac OS X";
            }

            @Override
            String userName() {
                return "alice";
            }

            @Override
            Path managedConfigDir() {
                return tempDir.resolve("no-such-managed-dir");
            }

            @Override
            Path managedPreferencesRoot() {
                return prefs;
            }
        };
        gen.generate(createContext());

        assertFalse(Files.exists(tempDir.resolve(".opencode/agents/camel-ship-worker.md")),
                "Ship worker must not be generated when per-user macOS managed preferences are present");
    }

    @Test
    void shipWorkerGeneratedOnMacWithoutManagedPreferences() throws Exception {
        OpenCodeGenerator gen = new OpenCodeGenerator() {
            @Override
            String osName() {
                return "Mac OS X";
            }

            @Override
            Path managedConfigDir() {
                return tempDir.resolve("no-such-managed-dir");
            }

            @Override
            Path managedPreferencesRoot() {
                return tempDir.resolve("no-such-prefs");
            }
        };
        gen.generate(createContext());

        assertTrue(Files.exists(tempDir.resolve(".opencode/agents/camel-ship-worker.md")),
                "Ship worker is generated on macOS when no managed preferences exist");
    }
}
