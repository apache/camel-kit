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
import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FuseMigrationPackTest {

    private FuseMigrationPack pack;

    @BeforeEach
    void setUp() {
        pack = new FuseMigrationPack();
    }

    @Test
    void detectSourceWithFuseBomInManagedDependencies() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-managed:pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed",
                        "groupId", "org.jboss.redhat-fuse",
                        "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1.fuse-sb2-7_11_1-00022-redhat-00002")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("7.11.1.fuse-sb2-7_11_1-00022-redhat-00002"), pack.detectVersion(graph));
    }

    @Test
    void detectSourceWithFuseCamelVersion() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "2.23.2.fuse-7_11_1-00015")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("7.x"), pack.detectVersion(graph));
    }

    @Test
    void excludesPlainCamel2x() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "2.25.4")));

        assertEquals(0.0, pack.detectSource(graph));
    }

    @Test
    void excludesRedHatCamel3x() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "3.20.1.redhat-00001")));

        assertEquals(0.0, pack.detectSource(graph));
    }

    @Test
    void sourcePathIsLimitedToTheModuleDeclaringFuseEvidence() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(artifact("legacy", "legacy/pom.xml"));
        graph.addNode(artifact("modern", "modern/pom.xml"));
        graph.addNode(new GraphNode(
                "maven-managed:legacy/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse", "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1", "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:modern/pom.xml:dependency camel-main",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.12.0", "source", "dependency camel-main",
                        "file", "modern/pom.xml")));
        graph.addNode(route("legacy-route", "legacy/src/main/resources/routes.xml"));
        graph.addNode(route("modern-route", "modern/src/main/resources/routes.xml"));

        assertEquals(Optional.of(java.nio.file.Path.of("legacy")), pack.detectSourcePath(graph));
    }

    @Test
    void multipleFuseModulesRemainDistinctInsteadOfWideningToTheirWorkspaceRoot() {
        ProjectGraph graph = new ProjectGraph();
        for (String module : List.of("billing", "orders")) {
            graph.addNode(artifact(module, module + "/pom.xml"));
            graph.addNode(new GraphNode(
                    "maven-managed:" + module + "/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                    NodeType.CONFIG_PROPERTY,
                    Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse",
                            "artifactId", "fuse-springboot-bom", "version", "7.11.1",
                            "file", module + "/pom.xml")));
            graph.addNode(route(module + "-route", module + "/src/main/resources/routes.xml"));
        }
        graph.addNode(artifact("modern", "new-app/pom.xml"));
        graph.addNode(route("modern-only", "new-app/src/main/resources/routes.xml"));

        assertEquals(List.of(java.nio.file.Path.of("billing"), java.nio.file.Path.of("orders")),
                pack.detectSourcePaths(graph));
    }

    @Test
    void FuseQualifierOnAnyCamelDependencyIsFamilyEvidence() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-camel-version:pom.xml:dependency camel-jms",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "2.23.2.fuse-7_11_1-00015",
                        "source", "dependency camel-jms", "file", "pom.xml")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("7.x"), pack.detectVersion(graph));
    }

    @Test
    void bomOnlyApplicationRemainsTheSourceWhenItHasNoParsedRoute() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven:com.example:legacy", NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "com.example", "artifactId", "legacy", "version", "1.0",
                        "packaging", "jar", "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-managed:legacy/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse", "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1", "file", "legacy/pom.xml")));
        graph.addNode(artifact("modern", "modern/pom.xml"));
        graph.addNode(route("modern-route", "modern/src/main/resources/routes.xml"));

        assertEquals(List.of(java.nio.file.Path.of("legacy")), pack.detectSourcePaths(graph));
    }

    @Test
    void aggregatorFuseBomDoesNotClassifyUnrelatedChildApplications() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven:com.example:root", NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "com.example", "artifactId", "root", "version", "1.0",
                        "packaging", "pom", "file", "pom.xml")));
        graph.addNode(new GraphNode(
                "maven-managed:pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse", "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1", "file", "pom.xml")));
        graph.addNode(artifact("legacy", "legacy/pom.xml"));
        graph.addNode(route("legacy-route", "legacy/src/main/resources/routes.xml"));
        graph.addNode(artifact("modern", "modern/pom.xml"));
        graph.addNode(new GraphNode(
                "maven-camel-version:modern/pom.xml:dependency camel-main", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.12.0", "source", "dependency camel-main",
                        "file", "modern/pom.xml")));
        graph.addNode(route("modern-route", "modern/src/main/resources/routes.xml"));

        assertEquals(0.0, pack.detectSource(graph));
        assertEquals(List.of(), pack.detectSourcePaths(graph));
    }

    @Test
    void parentFuseEvidenceMustMatchTheDeclaredVersion() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven:example:platform", NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "example", "artifactId", "platform", "version", "1",
                        "packaging", "pom", "file", "platform/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-managed:platform/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse", "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1", "file", "platform/pom.xml")));
        graph.addNode(artifact("modern", "modern/pom.xml"));
        graph.addNode(new GraphNode(
                "maven-parent:modern/pom.xml:example:platform", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "parent", "groupId", "example", "artifactId", "platform", "version", "2",
                        "file", "modern/pom.xml")));
        graph.addNode(new GraphNode(
                "camel-route:modern", NodeType.CAMEL_ROUTE,
                Map.of("id", "modern", "file", "modern/src/main/resources/routes.xml")));

        assertEquals(0.0, pack.detectSource(graph));
        assertEquals(List.of(), pack.detectSourcePaths(graph));
    }

    @Test
    void inheritingFuseApplicationRemainsSelectedWhenParentGavMatches() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven:example:platform", NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "example", "artifactId", "platform", "version", "1",
                        "packaging", "pom", "file", "platform/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-managed:platform/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse", "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1", "file", "platform/pom.xml")));
        graph.addNode(artifact("legacy", "legacy/pom.xml"));
        graph.addNode(new GraphNode(
                "maven-parent:legacy/pom.xml:example:platform", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "parent", "groupId", "example", "artifactId", "platform", "version", "1",
                        "file", "legacy/pom.xml")));
        graph.addNode(route("legacy", "legacy/src/main/resources/routes.xml"));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(List.of(java.nio.file.Path.of("legacy")), pack.detectSourcePaths(graph));
    }

    @Test
    void bomOnlyFuseModulesRemainCandidatesAlongsideModulesWithRoutes() {
        ProjectGraph graph = new ProjectGraph();
        for (String module : List.of("billing", "orders")) {
            graph.addNode(artifact(module, module + "/pom.xml"));
            graph.addNode(new GraphNode(
                    "maven-managed:" + module + "/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                    NodeType.CONFIG_PROPERTY,
                    Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse",
                            "artifactId", "fuse-springboot-bom", "version", "7.11.1",
                            "file", module + "/pom.xml")));
        }
        graph.addNode(route("orders-route", "orders/src/main/resources/routes.xml"));

        assertEquals(List.of(java.nio.file.Path.of("billing"), java.nio.file.Path.of("orders")),
                pack.detectSourcePaths(graph));
    }

    private static GraphNode artifact(String artifactId, String pom) {
        return new GraphNode(
                "maven:com.example:" + artifactId,
                NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "com.example", "artifactId", artifactId, "version", "1.0", "file", pom));
    }

    private static GraphNode route(String id, String file) {
        return new GraphNode("camel-route:" + id, NodeType.CAMEL_ROUTE, Map.of("id", id, "file", file));
    }
}
