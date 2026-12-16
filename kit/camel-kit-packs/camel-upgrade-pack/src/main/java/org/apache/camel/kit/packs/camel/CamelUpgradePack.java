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
package org.apache.camel.kit.packs.camel;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.camel.kit.graph.ProjectDiscovery;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.adapter.camel.CamelGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.graph.model.NodeType;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * Camel upgrade pack - handles Apache Camel 2.x and 3.x to Camel 4.x migrations.
 *
 * This pack is responsible for: - Detecting Camel 2.x and 3.x projects - Upgrading to Camel 4.x with YAML DSL -
 * Handling breaking API changes - Component deprecations and replacements
 *
 * Separated from Fuse migration per Issue #200. Note: Does NOT include JBoss Fuse - see FuseMigrationPack for that.
 */
public class CamelUpgradePack implements MigrationPack {

    private final CamelGraphAdapter graphAdapter = new CamelGraphAdapter();

    @Override
    public String packId() {
        return "camel-upgrade";
    }

    @Override
    public String displayName() {
        return "Apache Camel Upgrade (2.x/3.x → 4.x)";
    }

    @Override
    public List<String> supportedVersions() {
        // Separate testing required for each version per Issue #200
        return List.of("2.x", "3.x");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        DetectionData detection = detectionData(graph);
        List<String> versions = detection.legacyEvidence().stream().map(CamelUpgradePack::camelVersion).toList();
        if (versions.stream().anyMatch(RuntimeDetector::isLegacyUpstreamCamelVersion)) {
            return 1.0;
        }
        if (detection.hasKnownVersion()) {
            // A known version (Camel 4.x, Red Hat Camel 3.x, ...) rules out the legacy 2.x/3.x upgrade.
            return 0.0;
        }

        // Only fall back to the route count when version evidence is genuinely missing.
        int routes = graph.findByType(NodeType.CAMEL_ROUTE).size();
        if (routes > 0) {
            return 0.5; // Might be Camel without version info
        }

        return 0.0;
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Parsers registered via pack.yaml descriptor
        // See camel-upgrade-pack/src/main/resources/META-INF/camel-kit/packs/camel-upgrade/pack.yaml
        // Per review feedback: Point to shipped guides in the packaged catalog
        return List.of(
                "skills/camel-migrate/guides/camel-version-phase1.md",
                "skills/camel-migrate/guides/camel-version-phase2.md",
                "skills/camel-migrate/guides/camel2-component-mapping.md",
                "skills/camel-migrate/guides/camel2-dataformat-mapping.md",
                "skills/camel-migrate/guides/camel2-eip-mapping.md",
                "skills/camel-migrate/guides/camel2-language-mapping.md",
                "skills/camel-migrate/guides/camel2-platform-changes.md");
    }

    @Override
    public boolean enabledByDefault() {
        return false;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        return detectionData(graph).legacyEvidence().stream().map(CamelUpgradePack::camelVersion)
                .filter(RuntimeDetector::isLegacyUpstreamCamelVersion)
                .findFirst()
                .map(version -> version.startsWith("2.") ? "2.x" : "3.x");
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        DetectionData detection = detectionData(graph);
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectoryInMavenModules(
                graph, fields -> fields.get("file") != null && detection.legacyPomFiles().contains(fields.get("file")),
                false, NodeType.CAMEL_ROUTE);
    }

    @Override
    public List<java.nio.file.Path> detectSourcePaths(ProjectGraph graph) {
        DetectionData detection = detectionData(graph);
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectoriesInMavenModules(
                graph, fields -> fields.get("file") != null && detection.legacyPomFiles().contains(fields.get("file")),
                false, NodeType.CAMEL_ROUTE);
    }

    private static String camelVersion(java.util.Map<String, String> fields) {
        return fields.getOrDefault("version", fields.get("value"));
    }

    private static DetectionData detectionData(ProjectGraph graph) {
        List<Map<String, String>> properties = graph.findByType(NodeType.CONFIG_PROPERTY).stream()
                .map(node -> node.properties()).toList();
        Map<String, List<Map<String, String>>> propertiesByPom = properties.stream()
                .filter(fields -> fields.get("file") != null)
                .collect(java.util.stream.Collectors.groupingBy(
                        fields -> fields.get("file"), LinkedHashMap::new, java.util.stream.Collectors.toList()));
        Map<String, java.nio.file.Path> applicationPoms = new LinkedHashMap<>();
        graph.findByType(NodeType.MAVEN_ARTIFACT).stream().map(node -> node.properties())
                .filter(fields -> fields.getOrDefault("file", "").endsWith("pom.xml"))
                .filter(fields -> !"pom".equals(fields.get("packaging")))
                .forEach(fields -> {
                    String file = fields.get("file");
                    java.nio.file.Path path = java.nio.file.Path.of(file).normalize();
                    applicationPoms.put(file, path.getParent() == null ? java.nio.file.Path.of("") : path.getParent());
                });

        if (applicationPoms.isEmpty()) {
            Map<String, List<Map<String, String>>> byPom = propertiesByPom;
            Set<String> fuseEvidenceFiles = new HashSet<>();
            properties.stream().filter(RuntimeDetector::isFuseEvidence).map(fields -> fields.get("file"))
                    .filter(java.util.Objects::nonNull).forEach(fuseEvidenceFiles::add);
            List<Map<String, String>> selected = new java.util.ArrayList<>();
            Set<String> legacyFiles = new HashSet<>();
            boolean known = false;
            for (var entry : byPom.entrySet()) {
                List<Map<String, String>> effective = effectiveEvidence(entry.getValue());
                if (effective.isEmpty()) {
                    continue;
                }
                known = true;
                if (fuseEvidenceFiles.contains(entry.getKey())) {
                    continue;
                }
                if (effective.stream()
                        .anyMatch(fields -> RuntimeDetector.isLegacyUpstreamCamelVersion(camelVersion(fields)))) {
                    legacyFiles.add(entry.getKey());
                    selected.addAll(effective);
                }
            }
            if (byPom.isEmpty()) {
                selected.addAll(properties.stream()
                        .filter(fields -> "camel.version".equals(fields.get("name"))
                                || isKnownCamelEvidence(fields))
                        .filter(fields -> RuntimeDetector.isLegacyUpstreamCamelVersion(camelVersion(fields)))
                        .filter(fields -> !RuntimeDetector.isFuseProject(graph)).toList());
                known = !ProjectDiscovery.discover(graph).allCamelVersions().isEmpty()
                        || properties.stream().anyMatch(CamelUpgradePack::isKnownCamelEvidence);
            }
            return new DetectionData(selected, Set.copyOf(legacyFiles), known);
        }

        Set<java.nio.file.Path> fuseApplications = Set.copyOf(
                org.apache.camel.kit.packs.MigrationPackSelector.modulesWithFamilyEvidence(
                        graph, RuntimeDetector::isFuseEvidence));
        List<Map<String, String>> effectiveEvidence = new java.util.ArrayList<>();
        Set<String> legacyFiles = new HashSet<>();
        boolean hasKnownVersion = false;
        for (var entry : applicationPoms.entrySet()) {
            String pomFile = entry.getKey();
            List<Map<String, String>> pomEvidence = propertiesByPom.getOrDefault(pomFile, List.of());
            List<Map<String, String>> selectedEvidence = effectiveEvidence(pomEvidence);
            if (selectedEvidence.isEmpty()) {
                continue;
            }
            hasKnownVersion = true;
            if (fuseApplications.contains(entry.getValue())) {
                continue;
            }
            effectiveEvidence.addAll(selectedEvidence);
            if (selectedEvidence.stream()
                    .anyMatch(fields -> RuntimeDetector.isLegacyUpstreamCamelVersion(camelVersion(fields)))) {
                legacyFiles.add(pomFile);
            }
        }
        List<Map<String, String>> legacy = effectiveEvidence.stream()
                .filter(fields -> legacyFiles.contains(fields.get("file")))
                .filter(fields -> RuntimeDetector.isLegacyUpstreamCamelVersion(camelVersion(fields))).toList();
        return new DetectionData(legacy, Set.copyOf(legacyFiles), hasKnownVersion);
    }

    private static List<Map<String, String>> effectiveEvidence(List<Map<String, String>> pomEvidence) {
        List<Map<String, String>> dependencies = pomEvidence.stream()
                .filter(fields -> "camel-version-evidence".equals(fields.get("kind")))
                .filter(fields -> fields.getOrDefault("source", "").startsWith("dependency "))
                .filter(fields -> !fields.getOrDefault("source", "").contains("camel-quarkus"))
                .filter(fields -> isResolvedVersion(camelVersion(fields))).toList();
        if (!dependencies.isEmpty()) {
            return dependencies;
        }
        List<Map<String, String>> starterDependencies = pomEvidence.stream()
                .filter(fields -> "camel-starter-version-evidence".equals(fields.get("kind")))
                .filter(fields -> fields.getOrDefault("source", "").startsWith("dependency "))
                .filter(fields -> isResolvedVersion(camelVersion(fields))).toList();
        if (!starterDependencies.isEmpty()) {
            return starterDependencies;
        }
        List<Map<String, String>> property = pomEvidence.stream()
                .filter(fields -> "property camel.version".equals(fields.get("source")))
                .filter(fields -> isResolvedVersion(camelVersion(fields))).toList();
        if (!property.isEmpty()) {
            return property;
        }
        return pomEvidence.stream().filter(CamelUpgradePack::isKnownCamelEvidence)
                .filter(fields -> isResolvedVersion(camelVersion(fields))).toList();
    }

    private static boolean isResolvedVersion(String version) {
        return version != null && !version.isBlank() && !version.contains("${") && !"managed".equals(version);
    }

    private static boolean isKnownCamelEvidence(java.util.Map<String, String> fields) {
        String artifact = fields.getOrDefault("artifactId", "");
        String group = fields.getOrDefault("groupId", "");
        boolean core = "camel.version".equals(fields.get("name"))
                || "camel-version-evidence".equals(fields.get("kind"))
                || "camel-starter-version-evidence".equals(fields.get("kind"))
                || ("managed".equals(fields.get("kind")) || "parent".equals(fields.get("kind")))
                        && (("org.apache.camel".equals(group)
                                && ("camel-core".equals(artifact) || "camel-bom".equals(artifact)))
                                || ("org.apache.camel.springboot".equals(group)
                                        && "camel-spring-boot-bom".equals(artifact))
                                || ("com.redhat.camel.springboot.platform".equals(group)
                                        && "camel-spring-boot-bom".equals(artifact)));
        return core && camelVersion(fields) != null && !camelVersion(fields).isBlank()
                && !camelVersion(fields).contains("${") && !"managed".equals(camelVersion(fields));
    }

    private record DetectionData(List<Map<String, String>> legacyEvidence, Set<String> legacyPomFiles,
            boolean hasKnownVersion) {
    }

}
