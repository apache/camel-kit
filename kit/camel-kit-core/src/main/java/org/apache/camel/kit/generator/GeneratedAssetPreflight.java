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
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.config.CamelCli;
import org.apache.camel.kit.util.ConfinedPaths;
import org.apache.camel.kit.workflow.WorkflowManifestLoader;

/** Checks only generated agent paths, allowing unrelated worktrees and custom assets. */
public final class GeneratedAssetPreflight {
    private GeneratedAssetPreflight() {
    }

    public static void check(InitContext ctx) throws IOException {
        var workflow = WorkflowManifestLoader.loadDefault();
        Set<Path> outputs = new LinkedHashSet<>();
        outputs.add(ctx.projectDir().resolve("AGENTS.md"));
        outputs.add(ctx.skillsDir());
        for (String asset : CamelCli.ASSETS) {
            outputs.add(ctx.projectDir().resolve(".camel-kit/mcp").resolve(asset));
        }
        outputs.add(ctx.projectDir().resolve(ctx.agent().mcpConfigPath()));
        for (var command : workflow.generatedCommandStubs()) {
            if (ctx.agent().generatesCommandStubs() || command.isSkillOnly(ctx.agentName())) {
                outputs.add(ctx.commandStub(command.name()));
            }
        }
        for (var template : AgentRegistry.descriptor(ctx.agentName()).templates()) {
            outputs.add(ctx.projectDir().resolve(template.target()));
        }
        for (Path output : outputs) {
            ConfinedPaths.requirePath(ctx.projectDir(), output);
        }
        ConfinedPaths.requireTree(ctx.projectDir(), ctx.skillsDir().resolve("shared"));
        for (var skill : workflow.skills()) {
            ConfinedPaths.requireTree(ctx.projectDir(), ctx.skillsDir().resolve(skill.name()));
        }
    }
}
