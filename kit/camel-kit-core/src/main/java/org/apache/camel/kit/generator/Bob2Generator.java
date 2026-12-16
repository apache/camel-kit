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

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;

public class Bob2Generator extends DefaultGenerator {

    @Override
    public void generate(InitContext ctx) throws Exception {
        GeneratedAssetCleaner.deleteRegularFile(ctx, ctx.projectDir().resolve(".bob/rules-camel-ship/ship.md"));
        BobGeneratedAssetCleaner.deleteLegacyModeRules(ctx);
        BobGeneratedAssetCleaner.deleteBob1Assets(ctx);
        super.generate(ctx);
        generateRegisteredResources(ctx);
    }

    private void generateRegisteredResources(InitContext ctx) throws Exception {
        for (AgentDescriptor.TemplateInstall template : AgentRegistry.descriptor("bob2").templates()) {
            if (".bob/custom_modes.yaml".equals(template.target())) {
                String modes = new QuteTemplateEngine().render(template.source(), AgentsMdGenerator.templateData(ctx));
                ctx.files().write(ctx.projectDir().resolve(template.target()), modes);
            } else if (!PersonaResourceInstaller.isPersonaTemplate(template)) {
                copyTemplateResource(ctx, template.source(), ctx.projectDir().resolve(template.target()));
            }
        }
    }

}
