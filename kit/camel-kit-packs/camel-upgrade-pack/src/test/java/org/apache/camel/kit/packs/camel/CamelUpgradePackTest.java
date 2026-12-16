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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;
import org.apache.camel.kit.graph.parser.PomParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class CamelUpgradePackTest {

    private CamelUpgradePack pack;

    @BeforeEach
    void setUp() {
        pack = new CamelUpgradePack();
    }

    @Test
    void detectSourceWithCamel2x() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "2.25.4")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("2.x"), pack.detectVersion(graph));
    }

    @Test
    void detectSourceWithCamel3x() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "3.20.1")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("3.x"), pack.detectVersion(graph));
    }

    @Test
    void excludesCamel4EvenWithRoutes() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "4.22.1")));
        graph.addNode(new GraphNode(
                "camel-route:orders",
                NodeType.CAMEL_ROUTE,
                Map.of("id", "orders")));
        graph.addNode(new GraphNode(
                "camel-route:payments",
                NodeType.CAMEL_ROUTE,
                Map.of("id", "payments")));

        assertEquals(0.0, pack.detectSource(graph), "Camel 4 projects must not be selected for legacy upgrade");
        assertEquals(Optional.empty(), pack.detectVersion(graph));
    }

    @Test
    void fallbackToRouteCountOnlyWhenVersionIsUnknown() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "camel-route:orders",
                NodeType.CAMEL_ROUTE,
                Map.of("id", "orders")));

        assertEquals(0.5, pack.detectSource(graph), "Fallback to 0.5 confidence only when version is missing");
    }

    @Test
    void excludesFuseAndRedHatVersions() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "2.23.2.fuse-7_11_1-00015")));

        assertEquals(0.0, pack.detectSource(graph), "Fuse versions must be handled by FuseMigrationPack");
    }

    @Test
    void managedCamelFourSpringBootBomExcludesLegacyUpgrade() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(managed("org.apache.camel.springboot", "camel-spring-boot-bom", "4.12.0"));

        assertEquals(0.0, pack.detectSource(graph), "A managed Camel 4 BOM must not select the legacy upgrade pack");
        assertEquals(Optional.empty(), pack.detectVersion(graph));
    }

    @Test
    void redHatCamelFourSpringBootPlatformExcludesLegacyUpgradeBeforeRouteFallback(@TempDir Path root)
            throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>redhat-app</artifactId><version>1</version>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>com.redhat.camel.springboot.platform</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>4.14.4.redhat-00010</version>
                    <type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                  <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies>
                </project>
                """);
        ProjectGraph graph = new ProjectGraph();
        new PomParser().parse(root, graph);
        graph.addNode(new GraphNode(
                "camel-route:orders", NodeType.CAMEL_ROUTE, Map.of("id", "orders")));

        assertEquals(0.0, pack.detectSource(graph),
                "A known Red Hat Camel 4 platform must not fall through to legacy route-count detection");
        assertEquals(Optional.empty(), pack.detectVersion(graph));
    }

    @Test
    void managedCamelFourBomWithRoutesAndNoCamelVersionPropertyExcludesLegacyUpgrade() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(managed("org.apache.camel.springboot", "camel-spring-boot-bom", "4.12.0"));
        graph.addNode(new GraphNode(
                "camel-route:orders",
                NodeType.CAMEL_ROUTE,
                Map.of("id", "orders")));

        assertEquals(0.0, pack.detectSource(graph),
                "A known Camel 4 BOM must win over the route-count fallback");
    }

    @Test
    void managedCamelBomAndManagedCamelCoreFallbacksAreRead() {
        ProjectGraph camelBom = new ProjectGraph();
        camelBom.addNode(managed("org.apache.camel", "camel-bom", "4.22.1"));
        assertEquals(0.0, pack.detectSource(camelBom));

        ProjectGraph legacyBom = new ProjectGraph();
        legacyBom.addNode(managed("org.apache.camel", "camel-bom", "2.25.4"));
        assertEquals(1.0, pack.detectSource(legacyBom));
        assertEquals(Optional.of("2.x"), pack.detectVersion(legacyBom));

        ProjectGraph managedCore = new ProjectGraph();
        managedCore.addNode(managed("org.apache.camel", "camel-core", "3.20.1"));
        assertEquals(1.0, pack.detectSource(managedCore));
        assertEquals(Optional.of("3.x"), pack.detectVersion(managedCore));
    }

    private static GraphNode managed(String groupId, String artifactId, String version) {
        return new GraphNode(
                "maven-managed:pom.xml:" + groupId + ":" + artifactId,
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", groupId, "artifactId", artifactId, "version", version));
    }

    @Test
    void camelMainDependencyAtCamelFourExcludesLegacyUpgradeDespiteRoutes() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-camel-version:pom.xml:dependency camel-main",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.12.0", "source", "dependency camel-main",
                        "file", "pom.xml")));
        graph.addNode(new GraphNode("camel-route:orders", NodeType.CAMEL_ROUTE, Map.of("id", "orders")));

        assertEquals(0.0, pack.detectSource(graph), "A versioned Camel 4 dependency must win over the route fallback");
        assertEquals(Optional.empty(), pack.detectVersion(graph));
    }

    @Test
    void redHatCamelStarterEvidenceKeepsTheApplicationInFuse() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven:example:fuse-app", NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "example", "artifactId", "fuse-app", "version", "1",
                        "packaging", "jar", "file", "pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:pom.xml:dependency camel-spring-boot-starter",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-starter-version-evidence", "version", "2.23.2.redhat-00001",
                        "source", "dependency camel-spring-boot-starter", "file", "pom.xml")));
        graph.addNode(new GraphNode(
                "camel-route:orders", NodeType.CAMEL_ROUTE, Map.of("id", "orders", "file", "src/routes.xml")));

        assertEquals(0.0, pack.detectSource(graph),
                "Fuse starter evidence must not be reclassified as an upstream Camel upgrade");
        assertEquals(Optional.empty(), pack.detectVersion(graph));
    }

    @Test
    void legacyVersionEvidenceFromDependencySelectsUpgrade() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-camel-version:pom.xml:dependency camel-core",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "3.20.1", "source", "dependency camel-core",
                        "file", "pom.xml")));

        assertEquals(1.0, pack.detectSource(graph));
    }

    @Test
    void fuseBomTakesPrecedenceOverUpstreamCamelVersion() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-managed:pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse", "artifactId", "fuse-springboot-bom",
                        "version", "7.11.1")));
        graph.addNode(new GraphNode(
                "maven-property:camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "camel.version", "value", "2.23.2")));

        assertEquals(0.0, pack.detectSource(graph), "Fuse BOM evidence must exclude upstream Camel upgrade detection");
    }

    @Test
    void upstreamCamelCandidateInSiblingModuleSurvivesFuseEvidence() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-managed:legacy/pom.xml:org.jboss.redhat-fuse:fuse-springboot-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.jboss.redhat-fuse",
                        "artifactId", "fuse-springboot-bom", "version", "7.11.1", "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:legacy/pom.xml:dependency camel-core",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "2.23.2",
                        "source", "dependency camel-core", "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:modern/pom.xml:dependency camel-main",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "3.22.0",
                        "source", "dependency camel-main", "file", "modern/pom.xml")));
        graph.addNode(new GraphNode(
                "route:fuse", NodeType.CAMEL_ROUTE,
                Map.of("id", "fuse", "file", "legacy/src/main/resources/fuse.xml")));
        graph.addNode(new GraphNode(
                "route:modern", NodeType.CAMEL_ROUTE,
                Map.of("id", "modern", "file", "modern/src/main/resources/modern.xml")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("3.x"), pack.detectVersion(graph));
        assertEquals(Optional.of(java.nio.file.Path.of("modern")), pack.detectSourcePath(graph));
    }

    @Test
    void camelQuarkusPlatformVersionIsNotLegacyCamelCoreEvidence() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-managed:quarkus/pom.xml:org.apache.camel.quarkus:camel-quarkus-bom",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "managed", "groupId", "org.apache.camel.quarkus",
                        "artifactId", "camel-quarkus-bom", "version", "3.15.0", "file", "quarkus/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:quarkus/pom.xml:property camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.8.0",
                        "source", "property camel.version", "file", "quarkus/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:legacy/pom.xml:dependency camel-core",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "3.22.0",
                        "source", "dependency camel-core", "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "route:quarkus", NodeType.CAMEL_ROUTE,
                Map.of("id", "quarkus", "file", "quarkus/src/main/resources/quarkus.xml")));
        graph.addNode(new GraphNode(
                "route:legacy", NodeType.CAMEL_ROUTE,
                Map.of("id", "legacy", "file", "legacy/src/main/resources/legacy.xml")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("3.x"), pack.detectVersion(graph));
        assertEquals(Optional.of(java.nio.file.Path.of("legacy")), pack.detectSourcePath(graph));
    }

    @Test
    void sourcePathsKeepMultipleLegacyApplicationsDistinct() {
        ProjectGraph graph = new ProjectGraph();
        for (String module : List.of("legacy-a", "legacy-b")) {
            graph.addNode(pom(module, module + "/pom.xml", "jar"));
            graph.addNode(new GraphNode(
                    "maven-camel-version:" + module + "/pom.xml:dependency camel-core", NodeType.CONFIG_PROPERTY,
                    Map.of("kind", "camel-version-evidence", "version", "3.22.0",
                            "source", "dependency camel-core", "file", module + "/pom.xml")));
            graph.addNode(new GraphNode(
                    "route:" + module, NodeType.CAMEL_ROUTE,
                    Map.of("id", module, "file", module + "/src/main/resources/routes.xml")));
        }
        graph.addNode(pom("modern", "modern/pom.xml", "jar"));
        graph.addNode(new GraphNode(
                "maven-camel-version:modern/pom.xml:dependency camel-main", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.12.0",
                        "source", "dependency camel-main", "file", "modern/pom.xml")));
        graph.addNode(new GraphNode(
                "route:modern", NodeType.CAMEL_ROUTE,
                Map.of("id", "modern", "file", "modern/src/main/resources/routes.xml")));

        assertEquals(List.of(java.nio.file.Path.of("legacy-a"), java.nio.file.Path.of("legacy-b")),
                pack.detectSourcePaths(graph));
    }

    @Test
    void aggregatorLegacyVersionDoesNotSelectIndependentCamelFourChild() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(pom("platform", "pom.xml", "pom"));
        graph.addNode(new GraphNode(
                "maven-property:camel.version", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "3.22.0",
                        "source", "property camel.version", "file", "pom.xml")));
        graph.addNode(pom("modern", "modern/pom.xml", "jar"));
        graph.addNode(new GraphNode(
                "maven-camel-version:modern/pom.xml:dependency camel-main",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.12.0",
                        "source", "dependency camel-main", "file", "modern/pom.xml")));
        graph.addNode(new GraphNode(
                "route:modern", NodeType.CAMEL_ROUTE,
                Map.of("id", "modern", "file", "modern/src/main/resources/routes.xml")));

        assertEquals(0.0, pack.detectSource(graph));
        assertEquals(Optional.empty(), pack.detectVersion(graph));
    }

    @Test
    void childEffectiveCamelVersionOverridesLegacyAggregatorVersion() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(pom("platform", "pom.xml", "pom"));
        graph.addNode(new GraphNode(
                "maven-camel-version:pom.xml:property camel.version", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "3.22.0",
                        "source", "property camel.version", "file", "pom.xml")));
        graph.addNode(pom("legacy", "legacy/pom.xml", "jar"));
        graph.addNode(new GraphNode(
                "maven-parent:legacy/pom.xml:example:platform", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "parent", "groupId", "example", "artifactId", "platform", "version", "1",
                        "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:legacy/pom.xml:property camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "3.22.0",
                        "source", "property camel.version", "file", "legacy/pom.xml")));
        graph.addNode(new GraphNode(
                "route:legacy", NodeType.CAMEL_ROUTE,
                Map.of("id", "legacy", "file", "legacy/src/main/resources/routes.xml")));
        graph.addNode(pom("modern", "modern/pom.xml", "jar"));
        graph.addNode(new GraphNode(
                "maven-parent:modern/pom.xml:example:platform", NodeType.CONFIG_PROPERTY,
                Map.of("kind", "parent", "groupId", "example", "artifactId", "platform", "version", "1",
                        "file", "modern/pom.xml")));
        graph.addNode(new GraphNode(
                "maven-camel-version:modern/pom.xml:property camel.version",
                NodeType.CONFIG_PROPERTY,
                Map.of("kind", "camel-version-evidence", "version", "4.12.0",
                        "source", "property camel.version", "file", "modern/pom.xml")));
        graph.addNode(new GraphNode(
                "route:modern", NodeType.CAMEL_ROUTE,
                Map.of("id", "modern", "file", "modern/src/main/resources/routes.xml")));

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(List.of(java.nio.file.Path.of("legacy")), pack.detectSourcePaths(graph));
    }

    @Test
    void effectiveManagedAndExplicitDependencyVersionsOverrideInheritedCamelProperty(@TempDir Path root)
            throws Exception {
        writeCamelParent(root.resolve("managed-parent"), "4.12.0", "3.22.0");
        Path managedApp = Files.createDirectories(root.resolve("managed-app"));
        Files.writeString(managedApp.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><parent><groupId>example</groupId>
                <artifactId>managed-parent</artifactId><version>1</version>
                <relativePath>../managed-parent/pom.xml</relativePath></parent>
                <artifactId>managed-app</artifactId><dependencies><dependency>
                <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                </dependency></dependencies></project>
                """);
        writeCamelParent(root.resolve("explicit-parent"), null, "3.22.0");
        Path explicitApp = Files.createDirectories(root.resolve("explicit-app"));
        Files.writeString(explicitApp.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><parent><groupId>example</groupId>
                <artifactId>explicit-parent</artifactId><version>1</version>
                <relativePath>../explicit-parent/pom.xml</relativePath></parent>
                <artifactId>explicit-app</artifactId><dependencies><dependency>
                <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>4.12.0</version>
                </dependency></dependencies></project>
                """);
        writeCamelParent(root.resolve("legacy-parent"), "3.22.0", null);
        Path legacyApp = Files.createDirectories(root.resolve("legacy-app"));
        Files.writeString(legacyApp.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><parent><groupId>example</groupId>
                <artifactId>legacy-parent</artifactId><version>1</version>
                <relativePath>../legacy-parent/pom.xml</relativePath></parent>
                <artifactId>legacy-app</artifactId><dependencies><dependency>
                <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                </dependency></dependencies></project>
                """);

        ProjectGraph graph = new ProjectGraph();
        new PomParser().parse(root, graph);
        for (String module : List.of("managed-app", "explicit-app", "legacy-app")) {
            graph.addNode(new GraphNode(
                    "route:" + module, NodeType.CAMEL_ROUTE,
                    Map.of("id", module, "file", module + "/src/main/resources/route.xml")));
        }

        assertEquals(1.0, pack.detectSource(graph));
        assertEquals(Optional.of("3.x"), pack.detectVersion(graph));
        assertEquals(List.of(Path.of("legacy-app")), pack.detectSourcePaths(graph));
    }

    private static void writeCamelParent(Path directory, String importedBomVersion, String camelVersion)
            throws Exception {
        Files.createDirectories(directory);
        String bom = importedBomVersion == null ? "" : """
                <dependencyManagement><dependencies><dependency>
                <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                <version>VERSION_PLACEHOLDER</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """.replace("VERSION_PLACEHOLDER", importedBomVersion);
        String property = camelVersion == null
                ? "" : "<properties><camel.version>" + camelVersion
                       + "</camel.version></properties>";
        Files.writeString(directory.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>ARTIFACT_PLACEHOLDER</artifactId><version>1</version><packaging>pom</packaging>
                PROPERTY_PLACEHOLDER BOM_PLACEHOLDER</project>
                """.replace("ARTIFACT_PLACEHOLDER", directory.getFileName().toString())
                .replace("PROPERTY_PLACEHOLDER", property).replace("BOM_PLACEHOLDER", bom));
    }

    private static GraphNode pom(String artifactId, String file, String packaging) {
        return new GraphNode(
                "maven:com.example:" + artifactId, NodeType.MAVEN_ARTIFACT,
                Map.of("groupId", "com.example", "artifactId", artifactId, "version", "1.0",
                        "packaging", packaging, "file", file));
    }
}
