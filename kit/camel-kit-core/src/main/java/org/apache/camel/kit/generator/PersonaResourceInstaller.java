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
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;

final class PersonaResourceInstaller {

    static final List<String> PERSONAS = List.of(
            "acr-moderator",
            "catalog-researcher",
            "code-quality-reviewer",
            "critic-behavioral-equivalence",
            "critic-boundary-compliance",
            "critic-performance",
            "critic-route-architecture",
            "critic-security",
            "implementation-engineer",
            "integration-architect",
            "knowledge-researcher",
            "migration-specialist",
            "spec-compliance-reviewer",
            "test-engineer");

    private final TemplateResourceCopier copier = new TemplateResourceCopier();

    void install(InitContext ctx) throws IOException {
        AgentDescriptor descriptor = AgentRegistry.descriptor(ctx.agentName());
        List<AgentDescriptor.TemplateInstall> personaTemplates = descriptor.templates().stream()
                .filter(PersonaResourceInstaller::isPersonaTemplate)
                .toList();
        if (personaTemplates.isEmpty()) {
            return;
        }
        String targetDirectory = targetDirectory(ctx).orElseThrow();
        Set<String> registeredPersonas = personaTemplates.stream()
                .map(template -> Path.of(template.target()).getFileName().toString().replaceFirst("\\.md$", ""))
                .collect(Collectors.toSet());
        if (!registeredPersonas.equals(Set.copyOf(PERSONAS))) {
            throw new IllegalStateException(
                    "Agent descriptor '" + ctx.agentName() + "' must register the complete persona library");
        }
        for (AgentDescriptor.TemplateInstall template : personaTemplates) {
            Path installed = ctx.projectDir().resolve(template.target());
            copier.copy(template.source(), installed);
            rewriteReferences(installed, targetDirectory);
        }
    }

    static Optional<String> targetDirectory(InitContext ctx) {
        Set<String> directories = AgentRegistry.descriptor(ctx.agentName()).templates().stream()
                .filter(PersonaResourceInstaller::isPersonaTemplate)
                .map(template -> parentTarget(template.target()))
                .collect(Collectors.toSet());
        if (directories.size() > 1) {
            throw new IllegalStateException(
                    "Agent descriptor '" + ctx.agentName() + "' registers personas in multiple directories");
        }
        return directories.stream().findFirst();
    }

    static String parentTarget(String target) {
        int separator = target.lastIndexOf('/');
        if (separator < 1) {
            throw new IllegalStateException("Persona target must include a parent directory: " + target);
        }
        return target.substring(0, separator);
    }

    static boolean isPersonaTemplate(AgentDescriptor.TemplateInstall template) {
        Path source = Path.of(template.source());
        return source.getNameCount() == 2 && "agents".equals(source.getName(0).toString())
                && source.getFileName().toString().endsWith(".md");
    }

    static void rewriteReferences(Path markdown, String targetDirectory) throws IOException {
        String content = Files.readString(markdown);
        String rewritten = rewriteReferences(content, targetDirectory);
        if (!rewritten.equals(content)) {
            AtomicFileWriter.write(markdown, rewritten);
        }
    }

    static String rewriteReferences(String content, String targetDirectory) {
        String rewritten = content
                .replace("`agents/`", "`" + targetDirectory + "/`")
                .replace("agents/[persona].md", targetDirectory + "/[persona].md")
                .replace("agents/critic-<lane>.md", targetDirectory + "/critic-<lane>.md");
        for (String persona : PERSONAS) {
            rewritten = rewritten.replace(
                    "agents/" + persona + ".md",
                    targetDirectory + "/" + persona + ".md");
        }
        return rewritten;
    }
}
