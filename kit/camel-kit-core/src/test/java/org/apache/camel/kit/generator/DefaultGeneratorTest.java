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
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.kit.config.AgentConfig;
import org.apache.camel.kit.config.AgentGeneratorStrategy;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.output.Printer;
import org.apache.camel.kit.workflow.WorkflowManifestLoader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DefaultGeneratorTest {

    private static final String COPILOT = AgentGeneratorStrategy.COPILOT.descriptorValue();
    private static final String PI = AgentGeneratorStrategy.PI.descriptorValue();

    @TempDir
    Path tempDir;

    private InitContext createContext(String agentName) {
        return createContext(agentName, tempDir, "camel-kit");
    }

    private InitContext createContext(String agentName, Path projectDir, String commandPrefix) {
        AgentConfig agent = AgentRegistry.get(agentName);
        String agentBaseFolder = agent.folder().substring(0, agent.folder().lastIndexOf("/"));
        Path commandsDir = projectDir.resolve(agent.folder());
        Path skillsDir = projectDir.resolve(agentBaseFolder + "/skills");
        return new InitContext(
                agent, agentName, commandsDir, skillsDir, projectDir,
                commandPrefix, Printer.noop());
    }

    @Test
    void generatesSlashCommands() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        assertTrue(Files.exists(ctx.commandsDir().resolve("camel-migrate.md")));
        assertTrue(Files.exists(ctx.commandsDir().resolve("camel-brainstorm.md")));
        assertTrue(Files.exists(ctx.commandsDir().resolve("camel-execute.md")));
        assertTrue(Files.exists(ctx.commandsDir().resolve("camel-start.md")));
        assertFalse(Files.exists(ctx.commandsDir().resolve("camel-flow.md")));
        assertFalse(Files.exists(ctx.commandsDir().resolve("camel-implement.md")));
        assertFalse(Files.exists(ctx.commandsDir().resolve("camel-test.md")));
        String content = Files.readString(ctx.commandsDir().resolve("camel-migrate.md"));
        assertTrue(content.contains("SKILL.md"));
    }

    @Test
    void copiesSkillsWithDispatch() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        assertTrue(Files.exists(ctx.skillsDir().resolve("camel-migrate/SKILL.md")));
        assertTrue(Files.exists(ctx.skillsDir().resolve("camel-brainstorm/SKILL.md")));
        String skillContent = Files.readString(ctx.skillsDir().resolve("camel-brainstorm/SKILL.md"));
        assertTrue(skillContent.contains("Dispatch"), "Dispatch block should be appended");
    }

    @Test
    void copiesSkillGuides() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        assertTrue(Files.isDirectory(ctx.skillsDir().resolve("camel-brainstorm/guides")));
        assertTrue(Files.isDirectory(ctx.skillsDir().resolve("camel-migrate/guides")));
    }

    @Test
    void substitutesStandaloneAndPluginCommandPrefixesAcrossGeneratedMarkdown() throws Exception {
        for (String commandPrefix : List.of("camel-kit", "camel kit")) {
            Path projectDir = tempDir.resolve(commandPrefix.contains(" ") ? "plugin" : "standalone");
            InitContext ctx = createContext("claude", projectDir, commandPrefix);
            new ClaudeGenerator().generate(ctx);

            String execute = Files.readString(ctx.skillsDir().resolve("camel-execute/SKILL.md"));
            assertTrue(execute.contains(commandPrefix + " plan analyze"));
            String graphGuide = Files.readString(
                    ctx.skillsDir().resolve("camel-brainstorm/guides/migration-graph-analysis.md"));
            String commandPrefixArgv = commandPrefix.contains(" ") ? "[\"camel\", \"kit\"]" : "[\"camel-kit\"]";
            assertTrue(graphGuide.contains("`" + commandPrefixArgv + "`"));
            assertTrue(graphGuide.contains(
                    "[*COMMAND_PREFIX_ARGV, \"graph\", \"stats\", \"--graph-file\", GRAPH_FILE]"));

            try (var files = Files.walk(ctx.skillsDir())) {
                for (Path markdown : files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".md"))
                        .toList()) {
                    String content = Files.readString(markdown);
                    assertFalse(content.contains("{COMMAND_PREFIX}"), markdown.toString());
                    assertFalse(content.contains("{COMMAND_PREFIX_ARGV}"), markdown.toString());
                }
            }
        }
    }

    @Test
    void leavesCommandPlaceholdersInUserSkillsUnchanged() throws Exception {
        InitContext ctx = createContext("claude");
        Path userSkill = ctx.skillsDir().resolve("custom/SKILL.md");
        Files.createDirectories(userSkill.getParent());
        Files.writeString(userSkill, "Document the literal {COMMAND_PREFIX} token");

        new ClaudeGenerator().generate(ctx);

        assertEquals("Document the literal {COMMAND_PREFIX} token", Files.readString(userSkill));
    }

    @Test
    void generatesMcpConfig() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        assertTrue(Files.exists(tempDir.resolve(ctx.agent().mcpConfigPath())));
    }

    @Test
    void knowledgeMcpAllowlistMatchesImplementedServerToolsContract() throws Exception {
        // camel-kit-knowledge is a sibling repository, so keep its tool contract local and explicit here.
        List<String> implementedKnowledgeTools = List.of(
                "camel_docs_component_info",
                "camel_docs_search",
                "camel_docs_cve_search",
                "camel_docs_release_info",
                "camel_docs_jira_lookup");
        assertEquals(implementedKnowledgeTools, WorkflowManifestLoader.loadDefault()
                .mcpServer("camel-knowledge")
                .allowedTools());

        ObjectMapper mapper = new ObjectMapper();
        for (String agentName : List.of("bob2", "claude", COPILOT, "qwen", "opencode", PI)) {
            InitContext ctx = createContext(agentName);
            new DefaultGenerator().generate(ctx);

            JsonNode knowledgeServer = readKnowledgeServerConfig(mapper, agentName);
            if (COPILOT.equals(agentName)) {
                assertEquals(implementedKnowledgeTools, jsonArrayToList(knowledgeServer.path("tools")),
                        agentName + " tools must only include implemented Knowledge MCP tools");
            } else if (PI.equals(agentName)) {
                assertEquals(implementedKnowledgeTools, jsonArrayToList(knowledgeServer.path("directTools")),
                        agentName + " directTools must only include implemented Knowledge MCP tools");
            } else if ("qwen".equals(agentName)) {
                assertEquals(implementedKnowledgeTools, jsonArrayToList(knowledgeServer.path("includeTools")),
                        agentName + " includeTools must only include implemented Knowledge MCP tools");
            } else if ("opencode".equals(agentName)) {
                assertFalse(knowledgeServer.has("autoApprove"));
                assertFalse(knowledgeServer.has("alwaysAllow"));
            } else {
                assertEquals(implementedKnowledgeTools, jsonArrayToList(knowledgeServer.path("autoApprove")),
                        agentName + " autoApprove must only include implemented Knowledge MCP tools");
                assertEquals(implementedKnowledgeTools, jsonArrayToList(knowledgeServer.path("alwaysAllow")),
                        agentName + " alwaysAllow must only include implemented Knowledge MCP tools");
            }
        }
    }

    @Test
    void generatesAgentsMd() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        Path agentsMd = ctx.projectDir().resolve("AGENTS.md");
        assertTrue(Files.exists(agentsMd));
        String content = Files.readString(agentsMd);
        assertTrue(content.contains("/camel-start"));
        assertTrue(content.contains("/camel-brainstorm"));
        assertTrue(content.contains("Laws"));
        assertTrue(content.contains("Camel 4.22 rules"));
        assertTrue(content.contains("routeConfiguration"));
        assertTrue(content.contains("never `steps` entries"));
        assertTrue(content.contains("\"60000\""));
        assertTrue(content.contains("not loaded as the project's own application or profile properties"));
        assertTrue(content.contains("best-effort redelivery on failure"));
        assertTrue(content.contains("config.properties"));
    }

    @Test
    void agentsMdNamesContextAuthorityByAPathFromTheProjectRoot() throws Exception {
        java.util.regex.Pattern named = java.util.regex.Pattern.compile("`([^`\\s]*shared/context-authority\\.md)`");
        for (String agentName : AgentRegistry.names()) {
            Path projectDir = tempDir.resolve("context-authority-" + agentName);
            InitContext ctx = createContext(agentName, projectDir, "camel-kit");
            AgentGeneratorFactory.create(agentName).generate(ctx);

            String content = Files.readString(ctx.projectDir().resolve("AGENTS.md"));
            java.util.regex.Matcher m = named.matcher(content);
            while (m.find()) {
                assertTrue(Files.exists(ctx.projectDir().resolve(m.group(1))),
                        agentName + ": AGENTS.md names " + m.group(1) + ", which does not exist from the project root");
            }
        }
    }

    @Test
    void yamlDslRuleSemanticsInGeneratedOutput() throws Exception {
        for (String agentName : AgentRegistry.names()) {
            Path projectDir = tempDir.resolve("yaml-rules-" + agentName);
            InitContext ctx = createContext(agentName, projectDir, "camel-kit");
            AgentGeneratorFactory.create(agentName).generate(ctx);

            Path agentsMd = ctx.projectDir().resolve("AGENTS.md");
            String content = Files.readString(agentsMd);
            assertTrue(content.contains("not loaded as the project's own application or profile properties"),
                    agentName + ": Rule 9 must preserve 'not loaded as' to distinguish separately supplied files");
            assertTrue(content.contains("best-effort redelivery on failure"),
                    agentName + ": Rule 15 must qualify CLIENT_ACKNOWLEDGE redelivery as best-effort");
        }
    }

    @Test
    void copiesIronLawsFile() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        Path ironLaws = ctx.skillsDir().resolve("shared/iron-laws.md");
        assertTrue(Files.exists(ironLaws));
    }

    @Test
    void directModeContractInGeneratedOutput() throws Exception {
        for (String agentName : AgentRegistry.names()) {
            Path projectDir = tempDir.resolve("direct-mode-" + agentName);
            InitContext ctx = createContext(agentName, projectDir, "camel-kit");
            AgentGeneratorFactory.create(agentName).generate(ctx);

            Path agentsMd = ctx.projectDir().resolve("AGENTS.md");
            String agentsContent = Files.readString(agentsMd);
            assertTrue(agentsContent.contains("direct mode"),
                    agentName + ": generated AGENTS.md Law 3 must reference direct-mode exception");

            Path ironLaws = ctx.skillsDir().resolve("shared/iron-laws.md");
            String lawsContent = Files.readString(ironLaws);
            assertTrue(lawsContent.contains("direct mode"),
                    agentName + ": installed iron-laws.md must scope Law 3 for direct mode");

            Path migrateSkill = ctx.skillsDir().resolve("camel-migrate/SKILL.md");
            String skillContent = Files.readString(migrateSkill);
            assertTrue(skillContent.contains("If any must be retained and Main is selected, stop"),
                    agentName + ": runtime safety gate must block retained Java/build logic with Main");
            assertFalse(skillContent.contains("If none must be retained and Main is selected"),
                    agentName + ": safety gate must require 'any', not 'none' — retained logic with Main must block");

            if (COPILOT.equals(agentName)) {
                Path instructions = ctx.projectDir().resolve(".github/copilot-instructions.md");
                String instructionsContent = Files.readString(instructions);
                assertTrue(instructionsContent.contains("direct mode"),
                        "copilot: primary copilot-instructions.md Law 3 must reference direct-mode exception");
            }
            if ("bob2".equals(agentName)) {
                String traitSection = skillContent.substring(skillContent.indexOf("Agent Optimization"));
                String[] traitParagraphs = traitSection.split("\n\n");

                String chainedParagraph = findParagraph(traitParagraphs, "chained and standalone");
                assertNotNull(chainedParagraph, "bob2: trait must have a chained/standalone paragraph");
                assertTrue(chainedParagraph.contains("switch to `camel-brainstorm-mode`"),
                        "bob2: chained/standalone must switch to camel-brainstorm-mode");

                String directParagraph = findParagraph(traitParagraphs, "direct mode");
                assertNotNull(directParagraph, "bob2: trait must have a direct-mode paragraph");
                assertTrue(directParagraph.contains("switch to `camel-execute-mode`"),
                        "bob2: direct mode must switch to camel-execute-mode");

                Path modesFile = ctx.projectDir().resolve(".bob/custom_modes.yaml");
                String modesContent = Files.readString(modesFile);
                String executeMode = yamlModeBlock(modesContent, "camel-execute-mode");
                assertTrue(executeMode.contains("- edit"),
                        "bob2: execute mode must grant unrestricted edit for direct migration");
                assertTrue(executeMode.contains("- subagent"),
                        "bob2: execute mode must grant subagent access");
                assertTrue(executeMode.contains("camel-worker"),
                        "bob2: execute mode must allow camel-worker subagents");
                assertTrue(executeMode.contains("active skill is /camel-execute"),
                        "bob2: execute mode instructions must scope plan analysis to /camel-execute");
                assertTrue(executeMode.contains("without plan analysis"),
                        "bob2: execute mode instructions must exempt direct migration from plan analysis");
                String brainstormMode = yamlModeBlock(modesContent, "camel-brainstorm-mode");
                assertTrue(brainstormMode.contains("fileRegex"),
                        "bob2: brainstorm mode must restrict edit to design artifacts");

                Path executeRule = ctx.projectDir().resolve(".bob/rules-camel-execute-mode/execute.md");
                String ruleContent = Files.readString(executeRule);
                assertTrue(ruleContent.contains("/camel-execute"),
                        "bob2: execute mode rule must reference /camel-execute for plan-based orchestration");
                assertTrue(ruleContent.contains("without plan analysis"),
                        "bob2: execute mode rule must explicitly scope out plan analysis for direct migration");
            }
        }
    }

    @Test
    void appliesSkillLevelTraits() throws Exception {
        InitContext ctx = createContext("claude");
        new ClaudeGenerator().generate(ctx);

        Path brainstormSkill = ctx.skillsDir().resolve("camel-brainstorm/SKILL.md");
        String content = Files.readString(brainstormSkill);
        assertTrue(content.contains("<!-- TRAIT:claude -->"), "Sentinel should be present");
        assertTrue(content.contains("AskUserQuestion"), "Claude trait content should be appended");
    }

    @Test
    void traitsAreIdempotent() throws Exception {
        InitContext ctx = createContext("claude");
        ClaudeGenerator generator = new ClaudeGenerator();
        generator.generate(ctx);
        generator.generate(ctx);

        Path brainstormSkill = ctx.skillsDir().resolve("camel-brainstorm/SKILL.md");
        String content = Files.readString(brainstormSkill);
        int count = content.split("<!-- TRAIT:claude -->").length - 1;
        assertEquals(1, count, "Trait sentinel should appear exactly once after double init");
    }

    @Test
    void appliesGuideLevelTraits() throws Exception {
        InitContext ctx = createContext("claude");
        new ClaudeGenerator().generate(ctx);

        Path implementerGuide = ctx.skillsDir().resolve("camel-execute/guides/implementer-context.md");
        assertTrue(Files.exists(implementerGuide), "Guide-level trait should create implementer-context.md");
        String content = Files.readString(implementerGuide);
        assertTrue(content.length() > 0, "Guide should have content");
    }

    @Test
    void generatesDebugCommand() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        assertTrue(Files.exists(ctx.commandsDir().resolve("camel-debug.md")));
        String content = Files.readString(ctx.commandsDir().resolve("camel-debug.md"));
        assertTrue(content.contains("SKILL.md"));
    }

    @Test
    void copiesDebugSkill() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        assertTrue(Files.exists(ctx.skillsDir().resolve("camel-debug/SKILL.md")));
        assertTrue(Files.isDirectory(ctx.skillsDir().resolve("camel-debug/guides")));
        assertTrue(Files.exists(ctx.skillsDir().resolve("camel-debug/guides/debug-workflow.md")));
    }

    @Test
    void substitutesVersionPlaceholdersInSkillFiles() throws Exception {
        InitContext ctx = createContext("bob2");
        new DefaultGenerator().generate(ctx);

        Path versionSelection = ctx.skillsDir().resolve("camel-brainstorm/guides/version-selection.md");
        assertTrue(Files.exists(versionSelection));
        String content = Files.readString(versionSelection);

        DistributionConfig dist = ctx.distribution();
        var quarkusMappings = dist.quarkusPlatformMappings();
        var springBootMappings = dist.springBootMappings();
        assertFalse(quarkusMappings.isEmpty(), "Expected explicit Quarkus platform mappings");
        assertFalse(springBootMappings.isEmpty(), "Expected explicit Spring Boot mappings");
        assertFalse(content.contains("{QUARKUS_PLATFORM_VERSION}"),
                "Placeholder should be substituted");
        assertTrue(content.contains(dist.quarkusPlatformVersion()),
                "Resolved value should appear");
        assertFalse(content.contains("{QUARKUS_PLATFORM_TABLE}"),
                "Table placeholder should be substituted");
        for (var entry : quarkusMappings.entrySet()) {
            assertTrue(content.contains(entry.getValue()),
                    "Mapping for " + entry.getKey() + " should appear in table");
        }
        assertFalse(content.contains("{SPRING_BOOT_VERSION}"),
                "Spring Boot version placeholder should be substituted");
        assertTrue(content.contains(dist.springBootVersion()),
                "Resolved Spring Boot value should appear");
        assertFalse(content.contains("{SPRING_BOOT_VERSION_TABLE}"),
                "Spring Boot table placeholder should be substituted");
        for (var entry : springBootMappings.entrySet()) {
            assertTrue(content.contains(entry.getValue()),
                    "Spring Boot mapping for " + entry.getKey() + " should appear in table");
        }

        String forage = Files.readString(ctx.skillsDir().resolve("shared/forage.md"));
        assertFalse(forage.contains("{FORAGE_VERSION_TABLE}"),
                "Forage table placeholder should be substituted");
        for (var entry : dist.forageVersionMappings().entrySet()) {
            assertTrue(forage.contains("| " + entry.getKey() + " | " + entry.getValue() + " |"),
                    "Forage mapping for " + entry.getKey() + " should appear in table");
        }

        String mcpSetup = Files.readString(ctx.skillsDir().resolve("shared/mcp-setup.md"));
        assertTrue(mcpSetup.contains(
                "org.apache.camel:camel-jbang-mcp:" + dist.camelMcpVersion() + ":runner"));
        assertTrue(mcpSetup.contains(dist.camelMcpRepos()));
        assertTrue(mcpSetup.contains(dist.camelCatalogRepos()));
        assertTrue(mcpSetup.contains(
                "io.github.luigidemasi:camel-kit-knowledge-mcp:" + dist.knowledgeMcpVersion() + ":runner"));
        assertTrue(mcpSetup.contains(
                "org.citrusframework:citrus-mcp-server:" + dist.citrusMcpVersion() + ":runner"));
        for (String placeholder : List.of(
                "CAMEL_MCP_VERSION",
                "CAMEL_MCP_REPOS",
                "CAMEL_CATALOG_REPOS",
                "KNOWLEDGE_VERSION",
                "KNOWLEDGE_MCP_REPOS",
                "CITRUS_MCP_VERSION",
                "CITRUS_MCP_REPOS")) {
            assertFalse(mcpSetup.contains("{" + placeholder + "}"),
                    placeholder + " should be substituted in installed skills");
        }
        assertTrue(mcpSetup.contains("{project.camelVersion}"),
                "Downstream workspace-property references must be preserved");

        String security = Files.readString(ctx.skillsDir().resolve("camel-design/guides/security.md"));
        assertTrue(security.contains(dist.camelMainSupported()));
        assertTrue(security.contains(dist.camelQuarkusVersion()));
        assertFalse(security.contains("{CAMEL_MAIN_SUPPORTED}"));
        assertFalse(security.contains("{CAMEL_QUARKUS_VERSION}"));
    }

    private JsonNode readKnowledgeServerConfig(ObjectMapper mapper, String agentName) throws IOException {
        AgentConfig agent = AgentRegistry.get(agentName);
        assertNotNull(agent, "Unknown agent: " + agentName);
        Path configPath = tempDir.resolve(agent.mcpConfigPath());
        JsonNode config = mapper.readTree(configPath.toFile());
        return config.path(agent.mcpServerContainerKey()).path("camel-knowledge");
    }

    private List<String> jsonArrayToList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private static String findParagraph(String[] paragraphs, String marker) {
        for (String p : paragraphs) {
            if (p.contains(marker)) {
                return p;
            }
        }
        return null;
    }

    private static String yamlModeBlock(String modes, String slug) {
        int start = modes.indexOf("slug: " + slug);
        if (start < 0) {
            return "";
        }
        int next = modes.indexOf("\n  - slug:", start + 1);
        return next < 0 ? modes.substring(start) : modes.substring(start, next);
    }
}
