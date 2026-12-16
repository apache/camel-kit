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
import java.util.List;

import org.apache.camel.kit.config.AgentConfig;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.output.Printer;
import org.apache.camel.kit.workflow.WorkflowManifest;
import org.apache.camel.kit.workflow.WorkflowManifest.WorkflowCommand;
import org.apache.camel.kit.workflow.WorkflowManifestLoader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class CommandStubGeneratorTest {

    @TempDir
    Path tempDir;

    @Test
    void writesGeneratedManifestCommandsOnly() throws Exception {
        InitContext ctx = createContext("qwen");
        Files.createDirectories(ctx.commandsDir());

        WorkflowManifest workflow = WorkflowManifestLoader.loadDefault();
        new CommandStubGenerator().generate(ctx, workflow);

        Path startCommand = ctx.commandsDir().resolve("camel-start.md");
        assertTrue(Files.isRegularFile(startCommand));
        assertFalse(Files.exists(ctx.commandsDir().resolve("camel-implement.md")));

        String content = Files.readString(startCommand);
        assertTrue(content.contains("Read .qwen/skills/camel-start/SKILL.md and follow those instructions"));
        assertTrue(content.contains("Requested input: {{args}}"));
    }

    @Test
    void writesPlainTextCommandsForMarkdownAgents() throws Exception {
        InitContext ctx = createContext("claude");
        Files.createDirectories(ctx.commandsDir());

        WorkflowManifest workflow = WorkflowManifestLoader.loadDefault();
        new CommandStubGenerator().generate(ctx, workflow);

        Path startCommand = ctx.commandsDir().resolve("camel-start.md");
        assertTrue(Files.isRegularFile(startCommand));

        String content = Files.readString(startCommand);
        assertTrue(content.contains("Read .claude/skills/camel-start/SKILL.md and follow those instructions"));
        assertFalse(content.startsWith("description = "));
    }

    @Test
    void writesBob2MarkdownCommandsWithFrontmatter() throws Exception {
        InitContext ctx = createContext("bob2");
        Files.createDirectories(ctx.commandsDir());

        WorkflowManifest workflow = WorkflowManifestLoader.loadDefault();
        new CommandStubGenerator().generate(ctx, workflow);

        Path executeCommand = ctx.commandsDir().resolve("camel-execute.md");
        assertTrue(Files.isRegularFile(executeCommand));

        String content = Files.readString(executeCommand);
        assertTrue(content.startsWith("---\n"));
        assertTrue(content.contains(
                "description: \"Execute a ready implementation plan derived from an approved design with an adversarial pre-filter and ordered spec and quality review.\""));
        assertTrue(content.contains("argument-hint: \"<pipeline-id-or-plan>\""));
        assertTrue(content.contains("Read .bob/skills/camel-execute/SKILL.md and follow those instructions"));
    }

    @Test
    void bobShipStubLoadsItsNativeRelaySkill() throws Exception {
        InitContext ctx = createContext("bob2");
        Files.createDirectories(ctx.commandsDir());

        new CommandStubGenerator().generate(ctx, WorkflowManifestLoader.loadDefault());

        String content = Files.readString(ctx.commandsDir().resolve("camel-ship.md"));
        assertTrue(content.contains(
                "Read .bob/skills/camel-ship/SKILL.md and follow those instructions"));
        assertFalse(content.contains("null"), "a missing placeholder must never be concatenated into the stub");
    }

    @Test
    void claudeShipStubLoadsItsNativeRelaySkill() throws Exception {
        InitContext ctx = createContext("claude");
        Files.createDirectories(ctx.commandsDir());

        new CommandStubGenerator().generate(ctx, WorkflowManifestLoader.loadDefault());

        String content = Files.readString(ctx.commandsDir().resolve("camel-ship.md"));
        assertTrue(content.contains(
                "Read .claude/skills/camel-ship/SKILL.md and follow those instructions. Requested input: $ARGUMENTS"));
        assertFalse(content.contains("camel-kit ship $ARGUMENTS"));
    }

    @Test
    void handlesEmptyGeneratedCommandStubsWithoutCreatingFiles() throws Exception {
        InitContext ctx = createContext("qwen");
        Files.createDirectories(ctx.commandsDir());

        new CommandStubGenerator().generate(ctx, workflowWithCommands(List.of()));

        try (var files = Files.list(ctx.commandsDir())) {
            assertEquals(0, files.count());
        }
    }

    private WorkflowManifest workflowWithCommands(List<WorkflowCommand> commands) {
        return new WorkflowManifest(
                "1.0",
                "Test workflow",
                commands,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null);
    }

    private InitContext createContext(String agentName) {
        AgentConfig agent = AgentRegistry.get(agentName);
        String agentBaseFolder = agent.folder().substring(0, agent.folder().lastIndexOf("/"));
        Path commandsDir = tempDir.resolve(agent.folder());
        Path skillsDir = tempDir.resolve(agentBaseFolder + "/skills");
        return new InitContext(
                agent, agentName, commandsDir, skillsDir, tempDir,
                "camel-kit", Printer.noop());
    }
}
