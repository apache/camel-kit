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
import java.util.Locale;

import org.apache.camel.kit.util.AnsiColors;
import org.apache.camel.kit.workflow.WorkflowManifest;
import org.apache.camel.kit.workflow.WorkflowManifest.WorkflowCommand;

class CommandStubGenerator {

    void generate(InitContext ctx, WorkflowManifest workflow) throws Exception {
        List<WorkflowCommand> commands = workflow.generatedCommandStubs().stream()
                .filter(command -> !command.isSkillOnly(ctx.agentName()))
                .toList();

        for (WorkflowCommand command : commands) {
            String content = commandContent(ctx, command);
            Path target = ctx.files().catalogOutput(ctx.commandStub(command.name()));
            Files.createDirectories(target.getParent());
            AtomicFileWriter.write(target, content);
        }

        ctx.printer().println(AnsiColors.green("✓") + " Created " + commands.size() + " command stubs");
    }

    private String commandContent(InitContext ctx, WorkflowCommand command) {
        String content;
        if ("camel-ship".equals(command.name())
                && !SkillResourceInstaller.NATIVE_SHIP_AGENTS.contains(ctx.agentName())) {
            String placeholder = ctx.agent().argPlaceholder();
            if (placeholder == null) {
                // No documented all-arguments placeholder for this harness — forward the options in prose.
                content = "Run `" + ctx.commandPrefix() + " ship` once, appending every option supplied to this "
                          + "command invocation verbatim. Add no defaults and do not orchestrate the workflow "
                          + "yourself. Return the command output and whether it succeeded.";
            } else {
                content = "Run `" + ctx.commandPrefix() + " ship " + placeholder
                          + "` once using the supplied Ship options. Add no defaults and do not orchestrate the "
                          + "workflow yourself. Return the command output and whether it succeeded.";
            }
        } else {
            content = "Read " + ctx.agent().skillsDirectory() + "/" + command.skill()
                      + "/SKILL.md and follow those instructions";
            String placeholder = ctx.agent().argPlaceholder();
            if (placeholder != null) {
                content += ". Requested input: " + placeholder;
            }
        }
        if ("opencode".equals(ctx.agentName()) && "camel-execute".equals(command.name())) {
            return wrapInOpenCodeMarkdown(command, content);
        }
        if ("bob2".equals(ctx.agentName())) {
            return wrapInBobMarkdown(command, content);
        }
        return content;
    }

    private String wrapInOpenCodeMarkdown(WorkflowCommand command, String content) {
        return String.format(Locale.ROOT, """
                ---
                description: "%s"
                agent: executor
                subtask: false
                ---
                %s
                """, yamlDoubleQuoted(command.description()), content);
    }

    private String wrapInBobMarkdown(WorkflowCommand command, String content) {
        return String.format(Locale.ROOT, """
                ---
                description: "%s"
                argument-hint: "%s"
                ---
                %s
                """, yamlDoubleQuoted(command.description()), yamlDoubleQuoted(commandArgumentHint(command)), content);
    }

    private String commandArgumentHint(WorkflowCommand command) {
        return switch (command.name()) {
            case "camel-start" -> "<request>";
            case "camel-brainstorm" -> "<integration-request>";
            case "camel-migrate" -> "<source-platform-or-artifacts>";
            case "camel-plan" -> "<design-spec-or-pipeline-id>";
            case "camel-execute" -> "<pipeline-id-or-plan>";
            case "camel-validate" -> "<pipeline-id-or-route-path>";
            case "camel-citrus" -> "<route-or-test-task>";
            case "camel-prototype" -> "<sample-request-or-continue>";
            case "camel-ship" -> "[ship-options]";
            case "camel-knowledge" -> "<camel-question>";
            case "camel-debug" -> "<error-or-route-path>";
            default -> "<arguments>";
        };
    }

    private String yamlDoubleQuoted(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
