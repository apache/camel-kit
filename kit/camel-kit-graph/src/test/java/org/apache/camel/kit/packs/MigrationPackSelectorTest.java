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
package org.apache.camel.kit.packs;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.graph.model.NodeType;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MigrationPackSelectorTest {

    private static class StubMigrationPack implements MigrationPack {
        private final String id;
        private final String name;
        private final double confidence;
        private final String version;

        StubMigrationPack(String id, String name, double confidence, String version) {
            this.id = id;
            this.name = name;
            this.confidence = confidence;
            this.version = version;
        }

        @Override
        public String packId() {
            return id;
        }

        @Override
        public String displayName() {
            return name;
        }

        @Override
        public List<String> supportedVersions() {
            return List.of("1.0");
        }

        @Override
        public double detectSource(ProjectGraph graph) {
            return confidence;
        }

        @Override
        public GraphTypeAdapter getGraphAdapter() {
            return null;
        }

        @Override
        public List<String> getMigrationGuides() {
            return List.of();
        }

        @Override
        public boolean enabledByDefault() {
            return false;
        }

        @Override
        public Optional<String> detectVersion(ProjectGraph graph) {
            return Optional.ofNullable(version);
        }
    }

    @Test
    void ambiguousDetectionWaitsForUserChoice() {
        MigrationPack mule = new StubMigrationPack("mule", "MuleSoft Mule", 0.50, "4.4.0");
        MigrationPack biztalk = new StubMigrationPack("biztalk", "Microsoft BizTalk", 0.40, "2020");

        MigrationPackSelector selector = new MigrationPackSelector(List.of(mule, biztalk));
        ProjectGraph graph = new ProjectGraph();

        // When ambiguous (scores within 0.20 threshold), selectPack should return empty to prompt user
        Optional<MigrationPack> autoSelected = selector.selectPack(graph, null);
        assertTrue(autoSelected.isEmpty(), "Ambiguous detection should not auto-select a winner");

        // Candidates and source path should be returned for user selection
        Path sourcePath = Path.of("src/test/mixed-project");
        List<MigrationPackSelector.PackDetectionResult> results = selector.getDetectionResults(graph, sourcePath);
        assertEquals(2, results.size());
        assertEquals("mule", results.get(0).packId);
        assertEquals(sourcePath, results.get(0).sourcePath);
        assertEquals("biztalk", results.get(1).packId);
        assertEquals(sourcePath, results.get(1).sourcePath);
    }

    @Test
    void mixedDirectoryCarriesSpecificCandidatePaths() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "mule-flow:mixed/mule/flows/order.xml:orderFlow",
                new NodeType("mule:flow"),
                Map.of("file", "mixed/mule/flows/order.xml")));
        graph.addNode(new GraphNode(
                "biztalk:orch:mixed/biztalk/orchestrations/OrderProcess.odx",
                new NodeType("biztalk:orchestration"),
                Map.of("file", "mixed/biztalk/orchestrations/OrderProcess.odx")));

        MigrationPack mule = new StubMigrationPack("mule", "MuleSoft Mule", 0.50, "4.4.0") {
            @Override
            public Optional<Path> detectSourcePath(ProjectGraph g) {
                return MigrationPackSelector.findEvidenceDirectory(g, new NodeType("mule:flow"));
            }
        };
        MigrationPack biztalk = new StubMigrationPack("biztalk", "Microsoft BizTalk", 0.40, "2020") {
            @Override
            public Optional<Path> detectSourcePath(ProjectGraph g) {
                return MigrationPackSelector.findEvidenceDirectory(g, new NodeType("biztalk:orchestration"));
            }
        };

        MigrationPackSelector selector = new MigrationPackSelector(List.of(mule, biztalk));
        Path mixedRoot = Path.of("mixed");
        List<MigrationPackSelector.PackDetectionResult> results = selector.getDetectionResults(graph, mixedRoot);

        assertEquals(2, results.size());
        assertEquals("mule", results.get(0).packId);
        assertEquals(Path.of("mixed/mule/flows"), results.get(0).sourcePath);
        assertEquals("biztalk", results.get(1).packId);
        assertEquals(Path.of("mixed/biztalk/orchestrations"), results.get(1).sourcePath);
    }

    @Test
    void evidenceInSeparateProjectDirectoriesKeepsProjectRootScope() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "flow:apps/order.xml", new NodeType("mule:flow"),
                Map.of("file", "apps/order.xml")));
        graph.addNode(new GraphNode(
                "flow:jobs/billing.xml", new NodeType("mule:flow"),
                Map.of("file", "jobs/billing.xml")));

        assertEquals(Optional.of(Path.of(".")), MigrationPackSelector.findEvidenceDirectory(
                graph, new NodeType("mule:flow")));
    }

    @Test
    void directModeResolvesAliases() {
        MigrationPack mule = new StubMigrationPack("mule", "MuleSoft Mule", 0.50, "4.4.0");
        MigrationPack camelUpgrade = new StubMigrationPack("camel-upgrade", "Camel Upgrade", 0.50, "2.23.2");
        MigrationPack fuse = new StubMigrationPack("fuse", "JBoss Fuse", 0.50, "7.11.0");
        MigrationPack biztalk = new StubMigrationPack("biztalk", "Microsoft BizTalk", 0.50, "2020");

        MigrationPackSelector selector = new MigrationPackSelector(List.of(mule, camelUpgrade, fuse, biztalk));
        ProjectGraph graph = new ProjectGraph();

        // Aliases: "mulesoft" -> "mule", "camel" -> "camel-upgrade", "redhat-fuse" -> "fuse"
        assertEquals("mule", selector.selectPack(graph, "mulesoft").orElseThrow().packId());
        assertEquals("mule", selector.selectPack(graph, "mule").orElseThrow().packId());
        assertEquals("camel-upgrade", selector.selectPack(graph, "camel").orElseThrow().packId());
        assertEquals("camel-upgrade", selector.selectPack(graph, "camel-upgrade").orElseThrow().packId());
        assertEquals("fuse", selector.selectPack(graph, "fuse").orElseThrow().packId());
        assertEquals("fuse", selector.selectPack(graph, "redhat-fuse").orElseThrow().packId());
        assertEquals("biztalk", selector.selectPack(graph, "biztalk").orElseThrow().packId());
    }

    @Test
    void clearWinnerIsSelectedAutomatically() {
        MigrationPack mule = new StubMigrationPack("mule", "MuleSoft Mule", 0.90, "4.4.0");
        MigrationPack biztalk = new StubMigrationPack("biztalk", "Microsoft BizTalk", 0.30, "2020");

        MigrationPackSelector selector = new MigrationPackSelector(List.of(mule, biztalk));
        ProjectGraph graph = new ProjectGraph();

        Optional<MigrationPack> autoSelected = selector.selectPack(graph, null);
        assertTrue(autoSelected.isPresent());
        assertEquals("mule", autoSelected.get().packId());
    }

    @Test
    void fuseBomInManagedDependenciesDetected() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-managed:pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed",
                        "groupId", "org.jboss.redhat-fuse",
                        "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1.fuse-sb2-7_11_1-00022-redhat-00002")));

        assertTrue(RuntimeDetector.isFuseProject(graph), "Should detect Fuse from managed BOM");
        assertEquals("7.11.1.fuse-sb2-7_11_1-00022-redhat-00002", RuntimeDetector.detectFuseVersion(graph));
    }

    @Test
    void fuseVersionWithFuseSuffixDetected() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "2.23.2.fuse-7_11_1-00015")));

        assertTrue(RuntimeDetector.isFuseProject(graph), "Should detect Fuse from .fuse- version qualifier");
        assertEquals("7.x", RuntimeDetector.detectFuseVersion(graph));
    }

    @Test
    void redHatCamel3IsNotDetectedAsFuse() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "3.20.1.redhat-00001")));

        assertFalse(RuntimeDetector.isFuseProject(graph), "Red Hat Camel 3.x is not JBoss Fuse");
    }
}
