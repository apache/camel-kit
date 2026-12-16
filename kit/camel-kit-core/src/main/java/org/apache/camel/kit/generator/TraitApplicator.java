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
import java.util.List;
import java.util.Set;

import org.apache.camel.kit.util.AnsiColors;
import org.apache.camel.kit.util.TemplateUtils;
import org.apache.camel.kit.workflow.SkillCatalog;
import org.apache.camel.kit.workflow.WorkflowManifest;

class TraitApplicator {

    private static final String APPEND_TRAIT_SUFFIX = ".append.md";

    void apply(InitContext ctx, WorkflowManifest workflow) throws Exception {
        String traitsBasePath = "templates/traits/" + ctx.agentName() + "/";
        int traitCount = 0;
        Set<String> installed = SkillCatalog.bundled().paths();

        List<String> skillNames = workflow.skills().stream()
                .map(WorkflowManifest.WorkflowSkill::name)
                .toList();

        for (String skillName : skillNames) {
            String traitResourcePath = traitsBasePath + skillName + ".append.md";
            Path targetSkillMd = ctx.skillFile(skillName + "/SKILL.md");
            if (appendTraitIfExists(traitResourcePath, targetSkillMd, ctx)) {
                traitCount++;
            }

            traitCount += applyGuideTraits(traitsBasePath + skillName + "/", installed, skillName, ctx);
        }

        if (traitCount > 0) {
            ctx.printer().println(AnsiColors.green("✓") + " Applied " + traitCount
                                  + " agent traits for " + ctx.agentName());
        }
    }

    private int applyGuideTraits(String traitDirPath, Set<String> installed, String skillName, InitContext ctx)
            throws Exception {
        int count = 0;
        for (String traitFileName : TemplateUtils.listTemplateFiles(traitDirPath, APPEND_TRAIT_SUFFIX)) {
            String guideName = stripAppendSuffix(traitFileName);
            String guidePath = skillName + "/guides/" + guideName + ".md";
            if (!installed.contains(guidePath)) {
                continue;
            }
            String traitResourcePath = traitDirPath + guideName + APPEND_TRAIT_SUFFIX;
            Path targetGuide = ctx.skillFile(guidePath);
            if (appendTraitIfExists(traitResourcePath, targetGuide, ctx)) {
                count++;
            }
        }
        return count;
    }

    private boolean appendTraitIfExists(String traitResourcePath, Path targetFile, InitContext ctx) throws Exception {
        if (!Files.exists(targetFile)) {
            return false;
        }
        String traitContent;
        try {
            traitContent = TemplateUtils.readTemplate(traitResourcePath)
                    .replace("{COMMAND_PREFIX}", ctx.commandPrefix());
            var personaDirectory = PersonaResourceInstaller.targetDirectory(ctx);
            if (personaDirectory.isPresent()) {
                traitContent = PersonaResourceInstaller.rewriteReferences(traitContent, personaDirectory.get());
            }
        } catch (IOException e) {
            return false;
        }

        String sentinel = "<!-- TRAIT:" + ctx.agentName() + " -->";
        String existing = Files.readString(targetFile);
        if (existing.contains(sentinel)) {
            return false;
        }

        String closeSentinel = "<!-- /TRAIT:" + ctx.agentName() + " -->";
        AtomicFileWriter.write(targetFile,
                existing + "\n---\n\n" + sentinel + "\n" + traitContent + "\n" + closeSentinel + "\n");
        return true;
    }

    private static String stripAppendSuffix(String fileName) {
        return fileName.substring(0, fileName.length() - APPEND_TRAIT_SUFFIX.length());
    }
}
