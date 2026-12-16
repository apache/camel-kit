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
package org.apache.camel.kit.packs.mule;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.adapter.mule.MuleGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * Mule migration pack - handles MuleSoft Mule 3.x and 4.x to Apache Camel migration.
 *
 * This pack is responsible for: - Detecting Mule projects (3.x and 4.x) - Parsing Mule XML flows and DataWeave scripts
 * - Providing Mule→Camel component mappings - Version-specific migration rules
 *
 * Enabled by default per Issue #200 requirements.
 */
public class MuleMigrationPack implements MigrationPack {

    private final MuleGraphAdapter graphAdapter = new MuleGraphAdapter();

    @Override
    public String packId() {
        return "mule";
    }

    @Override
    public String displayName() {
        return "MuleSoft Mule Migration";
    }

    @Override
    public List<String> supportedVersions() {
        return List.of("3.x", "4.x");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        // Check for Mule-specific indicators
        double confidence = 0.0;

        // Check for Mule flows
        int flows = graph.findByType(MuleGraphAdapter.FLOW).size();
        if (flows > 0) {
            confidence += 0.5;
        }

        // Check for Mule dependencies in pom.xml
        String muleVersion = RuntimeDetector.findMavenProperty(graph, "mule.version");
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findMavenProperty(graph, "app.runtime");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule.runtime", "mule-core");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule", "mule-core");
        }

        if (muleVersion != null) {
            confidence += 0.5;
        }

        return Math.min(confidence, 1.0);
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Per review feedback: Parsers registered via pack.yaml descriptor
        // See mule-migration-pack/src/main/resources/META-INF/camel-kit/packs/mule/pack.yaml
        return List.of(
                "skills/camel-migrate/guides/mulesoft-phase1.md",
                "skills/camel-migrate/guides/mulesoft-phase2.md",
                "skills/camel-migrate/guides/mule-component-mapping.md",
                "skills/camel-migrate/guides/mule-dataweave-conversion.md");
    }

    @Override
    public boolean enabledByDefault() {
        // Mule migration is enabled by default per Issue #200
        return true;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        String muleVersion = RuntimeDetector.findMavenProperty(graph, "mule.version");
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findMavenProperty(graph, "app.runtime");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule.runtime", "mule-core");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule", "mule-core");
        }

        if (muleVersion != null) {
            // Determine major version
            if (muleVersion.startsWith("3.")) {
                return Optional.of("3.x");
            } else if (muleVersion.startsWith("4.")) {
                return Optional.of("4.x");
            }
            return Optional.of(muleVersion);
        }

        return Optional.empty();
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectoryInMavenModules(
                graph, MuleGraphAdapter.FLOW, MuleGraphAdapter.DATAWEAVE_SCRIPT);
    }

    @Override
    public List<java.nio.file.Path> detectSourcePaths(ProjectGraph graph) {
        List<java.nio.file.Path> pomDirectories = graph
                .findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .map(node -> node.properties())
                .filter(fields -> !"pom".equals(fields.get("packaging")))
                .map(fields -> fields.get("file"))
                .filter(file -> file != null && file.endsWith("pom.xml"))
                .map(MuleMigrationPack::relativePath)
                .filter(java.util.Objects::nonNull)
                .map(path -> path.getParent() == null ? java.nio.file.Path.of("") : path.getParent())
                .distinct()
                .toList();

        List<java.nio.file.Path> moduleRoots = new ArrayList<>();
        List<java.nio.file.Path> unownedDirectories = new ArrayList<>();
        for (var type : List.of(MuleGraphAdapter.FLOW, MuleGraphAdapter.DATAWEAVE_SCRIPT)) {
            for (var node : graph.findByType(type)) {
                java.nio.file.Path file = relativePath(node.properties().get("file"));
                if (file == null) {
                    continue;
                }
                java.nio.file.Path sourceDirectory
                        = file.getParent() == null ? java.nio.file.Path.of("") : file.getParent();
                java.nio.file.Path owner = pomDirectories.stream()
                        .filter(directory -> directory.toString().isEmpty() || sourceDirectory.startsWith(directory))
                        .max(Comparator.comparingInt(path -> path.toString().isEmpty() ? 0 : path.getNameCount()))
                        .orElse(null);
                if (owner == null) {
                    unownedDirectories.add(sourceDirectory);
                } else {
                    moduleRoots.add(owner);
                }
            }
        }
        if (!unownedDirectories.isEmpty()) {
            moduleRoots.add(commonDirectory(unownedDirectories));
        }
        return moduleRoots.stream().distinct()
                .sorted(Comparator.comparing(java.nio.file.Path::toString)).toList();
    }

    private static java.nio.file.Path relativePath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        java.nio.file.Path path = java.nio.file.Path.of(value.replace('\\', '/')).normalize();
        return path.isAbsolute() || path.startsWith("..") ? null : path;
    }

    private static java.nio.file.Path commonDirectory(List<java.nio.file.Path> directories) {
        java.nio.file.Path common = directories.getFirst();
        for (int i = 1; i < directories.size(); i++) {
            java.nio.file.Path candidate = directories.get(i);
            while (!candidate.startsWith(common) && common.getParent() != null) {
                common = common.getParent();
            }
            if (!candidate.startsWith(common)) {
                return java.nio.file.Path.of("");
            }
        }
        return common;
    }
}
