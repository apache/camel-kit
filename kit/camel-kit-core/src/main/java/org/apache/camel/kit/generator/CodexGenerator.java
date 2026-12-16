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
import java.util.Map;

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.util.AnsiColors;

/**
 * Generates repository-scoped OpenAI Codex assets.
 */
public class CodexGenerator extends DefaultGenerator {

    private static final String AGENTS_TEMPLATE = "templates/codex/agents-md.md";

    private final QuteTemplateEngine templateEngine = new QuteTemplateEngine();

    @Override
    public void generate(InitContext ctx) throws Exception {
        rejectSymlinkedManagedPaths(ctx);
        super.generate(ctx);
        installDescriptorTemplates(ctx);
    }

    private void rejectSymlinkedManagedPaths(InitContext ctx) {
        try {
            GeneratedAssetPreflight.check(ctx);
        } catch (IOException e) {
            throw new IllegalStateException("Refusing to generate Codex assets: " + e.getMessage(), e);
        }
    }

    private void installDescriptorTemplates(InitContext ctx) throws Exception {
        AgentDescriptor descriptor = AgentRegistry.descriptor(ctx.agentName());
        if (descriptor == null) {
            throw new IllegalArgumentException("Unsupported agent: " + ctx.agentName());
        }

        int customAgents = 0;
        for (AgentDescriptor.TemplateInstall template : descriptor.templates()) {
            if (PersonaResourceInstaller.isPersonaTemplate(template)) {
                continue;
            }
            Path target = ctx.projectDir().resolve(template.target());
            if (AGENTS_TEMPLATE.equals(template.source())) {
                ctx.files().write(target, templateEngine.render(
                        template.source(), Map.of("COMMAND_PREFIX", ctx.commandPrefix())));
            } else {
                copyTemplateResource(ctx, template.source(), target);
            }
            if (template.target().startsWith(".codex/agents/") && template.target().endsWith(".toml")) {
                customAgents++;
            }
        }

        ctx.printer().println(AnsiColors.green("✓") + " Generated " + customAgents + " Codex custom agents");
    }
}
