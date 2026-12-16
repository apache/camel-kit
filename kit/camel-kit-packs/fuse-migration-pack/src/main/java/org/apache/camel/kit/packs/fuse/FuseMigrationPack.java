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
package org.apache.camel.kit.packs.fuse;

import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.adapter.camel.CamelGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * Fuse migration pack - handles JBoss Fuse 6.x and 7.x to modern Camel 4.x migrations.
 *
 * This pack is responsible for: - Detecting JBoss Fuse 6.x and 7.x projects - Migrating to Camel 4.x with YAML DSL -
 * Handling Red Hat-specific components and configurations - Dealing with Fuse-specific dependencies (redhat-/fuse-
 * version qualifiers)
 *
 * Separated from Camel upgrade pack per Issue #200. Each version (6.x and 7.x) needs separate testing.
 */
public class FuseMigrationPack implements MigrationPack {

    private final CamelGraphAdapter graphAdapter = new CamelGraphAdapter();

    @Override
    public String packId() {
        return "fuse";
    }

    @Override
    public String displayName() {
        return "JBoss Fuse Migration (6.x/7.x → Camel 4.x)";
    }

    @Override
    public List<String> supportedVersions() {
        // Separate testing required for each version per Issue #200
        return List.of("6.x", "7.x");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        List<java.nio.file.Path> modules = org.apache.camel.kit.packs.MigrationPackSelector
                .modulesWithFamilyEvidence(graph, RuntimeDetector::isFuseEvidence);
        if (!modules.isEmpty()) {
            return 1.0;
        }
        boolean hasPomScopedEvidence = graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY)
                .stream().map(node -> node.properties())
                .anyMatch(fields -> RuntimeDetector.isFuseEvidence(fields) && fields.containsKey("file"));
        return hasPomScopedEvidence ? 0.0 : RuntimeDetector.isFuseProject(graph) ? 1.0 : 0.0;
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        // Fuse uses same graph structure as Camel
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Parsers registered via pack.yaml descriptor
        // See fuse-migration-pack/src/main/resources/META-INF/camel-kit/packs/fuse/pack.yaml
        return List.of(
                "skills/camel-migrate/guides/fuse-phase1.md",
                "skills/camel-migrate/guides/fuse-phase2.md");
    }

    @Override
    public boolean enabledByDefault() {
        return false;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        Optional<String> scopedVersion
                = graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                        .map(node -> node.properties())
                        .filter(RuntimeDetector::isFuseEvidence)
                        .map(RuntimeDetector::detectFuseEvidenceVersion)
                        .filter(version -> !"unknown".equals(version))
                        .findFirst();
        return scopedVersion.isPresent()
                ? scopedVersion
                : Optional.ofNullable(RuntimeDetector.detectFuseVersion(graph)).filter(v -> !"unknown".equals(v));
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        // Only modules that declare Fuse evidence belong to this migration; a sibling Camel 4 application does not.
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectoryInMavenModules(
                graph, RuntimeDetector::isFuseEvidence, org.apache.camel.kit.graph.model.NodeType.CAMEL_ROUTE);
    }

    @Override
    public List<java.nio.file.Path> detectSourcePaths(ProjectGraph graph) {
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectoriesInMavenModules(
                graph, RuntimeDetector::isFuseEvidence, org.apache.camel.kit.graph.model.NodeType.CAMEL_ROUTE);
    }

    @Override
    public boolean sourcePathRequired(ProjectGraph graph) {
        boolean hasPomScopedEvidence = graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY)
                .stream().map(node -> node.properties())
                .anyMatch(fields -> RuntimeDetector.isFuseEvidence(fields) && fields.get("file") != null);
        return hasPomScopedEvidence && org.apache.camel.kit.packs.MigrationPackSelector
                .modulesWithFamilyEvidence(graph, RuntimeDetector::isFuseEvidence).isEmpty();
    }
}
