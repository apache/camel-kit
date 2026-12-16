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

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.util.AnsiColors;

public class PiGenerator extends DefaultGenerator {

    private static final Set<String> RENDERED_TEMPLATES = Set.of(
            "templates/pi/agents-md.md");

    private final QuteTemplateEngine templateEngine = new QuteTemplateEngine();

    @Override
    public void generate(InitContext ctx) throws Exception {
        super.generate(ctx);

        Map<String, Object> data = AgentsMdGenerator.templateData(ctx);
        data.put("PI_VERSION", ctx.distribution().piVersion());
        data.put("PI_MCP_ADAPTER_VERSION", ctx.distribution().piMcpAdapterVersion());
        installDescriptorTemplates(ctx, data);
    }

    private void installDescriptorTemplates(InitContext ctx, Map<String, Object> data) throws Exception {
        AgentDescriptor descriptor = AgentRegistry.descriptor(ctx.agentName());
        if (descriptor == null) {
            throw new IllegalArgumentException("Unsupported agent: " + ctx.agentName());
        }

        boolean generatedGuard = false;
        for (AgentDescriptor.TemplateInstall template : descriptor.templates()) {
            if (PersonaResourceInstaller.isPersonaTemplate(template)) {
                continue;
            }
            Path target = ctx.projectDir().resolve(template.target());
            if (RENDERED_TEMPLATES.contains(template.source())) {
                ctx.files().write(target, templateEngine.render(template.source(), data));
            } else {
                copyTemplateResource(ctx, template.source(), target);
            }
            if (template.target().startsWith(".pi/extensions/")) {
                generatedGuard = true;
            }
        }

        if (generatedGuard) {
            ctx.printer().println(AnsiColors.green("✓") + " Generated Pi safety guard extension");
        }
    }
}
