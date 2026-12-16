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
package org.apache.camel.kit.graph.parser;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.EdgeType;
import org.apache.camel.kit.graph.model.NodeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class PomParserTest {

    private ProjectGraph graph;
    private static final Path TEST_PROJECT = Path.of("src/test/resources/testdata");

    @BeforeEach
    void setUp() {
        graph = new ProjectGraph();
        new PomParser().parse(TEST_PROJECT, graph);
    }

    @Test
    void malformedParentReportsTheDeclaringPom(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"),
                "<project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>"
                                                   + "<artifactId>root</artifactId><version>1</version></project>");
        Path child = Files.createDirectory(root.resolve("child")).resolve("pom.xml");
        Files.writeString(child,
                "<project><modelVersion>4.0.0</modelVersion><parent><groupId>example</groupId>"
                                 + "<artifactId>root</artifactId></parent><artifactId>child</artifactId></project>");
        var failure = assertThrows(IllegalArgumentException.class, () -> new PomParser().parse(root, graph));
        assertTrue(failure.getMessage().contains(child.toString()));
        assertTrue(failure.getMessage().contains("parent requires groupId, artifactId and version"));
    }

    @Test
    void parsesProjectArtifact() {
        assertTrue(graph.hasNode("maven:com.example:order-service"));
        assertEquals("1.0.0",
                graph.getNode("maven:com.example:order-service").properties().get("version"));
    }

    @Test
    void parsesDependencies() {
        assertTrue(graph.hasNode("maven:org.apache.camel:camel-core"));
        assertTrue(graph.hasNode("maven:org.apache.camel:camel-kafka"));
        assertTrue(graph.hasNode("maven:org.apache.camel:camel-jdbc"));
    }

    @Test
    void createsDependsOnEdges() {
        long depEdges = graph.getEdges().stream()
                .filter(e -> e.type().equals(EdgeType.DEPENDS_ON))
                .filter(e -> e.from().equals("maven:com.example:order-service"))
                .count();
        assertEquals(3, depEdges);
    }

    @Test
    void allNodesAreMavenArtifactType() {
        graph.findByType(NodeType.MAVEN_ARTIFACT).forEach(node -> assertEquals(NodeType.MAVEN_ARTIFACT, node.type()));
        assertTrue(graph.findByType(NodeType.MAVEN_ARTIFACT).size() >= 4,
                "Should have at least 4 MAVEN_ARTIFACT nodes (project + 3 deps from root pom)");
    }

    @Test
    void recordsTheParentAndImportedBomsSoDiscoveryCanResolveTheirVersions(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-parent</artifactId>
                    <version>3.3.5</version>
                  </parent>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1.0.0</version>
                  <properties><camel.version>4.8.0</camel.version></properties>
                  <dependencyManagement>
                    <dependencies>
                      <dependency>
                        <groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-spring-boot-bom</artifactId>
                        <version>${camel.version}</version>
                        <type>pom</type>
                        <scope>import</scope>
                      </dependency>
                    </dependencies>
                  </dependencyManagement>
                </project>
                """);
        ProjectGraph local = new ProjectGraph();

        new PomParser().parse(root, local);

        var parent = local.getNode("maven-parent:pom.xml:org.springframework.boot:spring-boot-starter-parent");
        assertNotNull(parent);
        assertEquals("parent", parent.properties().get("kind"));
        assertEquals("3.3.5", parent.properties().get("version"));
        var bom = local.getNode("maven-managed:pom.xml:org.apache.camel.springboot:camel-spring-boot-bom");
        assertNotNull(bom);
        assertEquals("managed", bom.properties().get("kind"));
        assertEquals("4.8.0", bom.properties().get("version"),
                "version should be resolved against declaring POM's properties");
        assertEquals("pom", bom.properties().get("type"));
        assertEquals("import", bom.properties().get("scope"));
    }

    @Test
    void resolvesVersionsAgainstDeclaringModulePropertiesToPreventCrossModuleCollision(@TempDir Path root)
            throws Exception {
        // Module a imports Camel Spring Boot BOM ${bom.version} with bom.version=4.8.0
        Files.createDirectories(root.resolve("module-a"));
        Files.writeString(root.resolve("module-a/pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId>
                  <artifactId>module-a</artifactId>
                  <version>1.0.0</version>
                  <properties>
                    <bom.version>4.8.0</bom.version>
                  </properties>
                  <dependencyManagement>
                    <dependencies>
                      <dependency>
                        <groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-spring-boot-bom</artifactId>
                        <version>${bom.version}</version>
                        <type>pom</type>
                        <scope>import</scope>
                      </dependency>
                    </dependencies>
                  </dependencyManagement>
                </project>
                """);

        // Module b has bom.version=1.0.0 (unrelated, no Camel)
        Files.createDirectories(root.resolve("module-b"));
        Files.writeString(root.resolve("module-b/pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId>
                  <artifactId>module-b</artifactId>
                  <version>1.0.0</version>
                  <properties>
                    <bom.version>1.0.0</bom.version>
                  </properties>
                </project>
                """);

        ProjectGraph reactor = new ProjectGraph();
        new PomParser().parse(root, reactor);

        var bom = reactor
                .getNode("maven-managed:module-a/pom.xml:org.apache.camel.springboot:camel-spring-boot-bom");
        assertNotNull(bom, "Camel Spring Boot BOM should be recorded");
        assertEquals("4.8.0", bom.properties().get("version"),
                "BOM version should be resolved from module-a's bom.version property, not module-b's");
        assertEquals("module-a/pom.xml", bom.properties().get("file"));
    }

    @Test
    void inheritsBomPropertiesFromMatchingParentDespiteSiblingShadowing(@TempDir Path root) throws Exception {
        String pom
                = "<project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>%s</artifactId><version>1</version>%s</project>";
        String parent
                = "<parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version><relativePath>../parent</relativePath></parent>";
        Path platform = Files.createDirectories(root.resolve("parent")).resolve("pom.xml");
        Files.writeString(platform,
                String.format(java.util.Locale.ROOT, pom, "platform",
                        "<properties><starter>4.2</starter><core>4.1</core></properties>"));
        Files.writeString(Files.createDirectories(root.resolve("sibling")).resolve("pom.xml"),
                String.format(java.util.Locale.ROOT, pom, "other",
                        "<properties><starter>3.0</starter><core>3.0</core></properties>"));
        Path leaf = Files.createDirectories(root.resolve("app")).resolve("pom.xml");
        String imports
                = """
                        <dependencyManagement><dependencies>
                          <dependency><groupId>org.apache.camel.springboot</groupId><artifactId>camel-spring-boot-bom</artifactId>
                            <type>pom</type><scope>import</scope><version>${starter}</version></dependency>
                          <dependency><groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                            <type>pom</type><scope>import</scope><version>${core}</version></dependency>
                        </dependencies></dependencyManagement>
                        """;
        Files.writeString(leaf, String.format(java.util.Locale.ROOT, pom, "app", parent + imports));
        var graph = new ProjectGraph();
        new PomParser().parse(root, graph);
        var discovery = org.apache.camel.kit.graph.ProjectDiscovery.discover(graph);
        assertEquals("4.1", discovery.camelVersion());
        assertEquals("4.2", discovery.platformBomVersion());
        Files.writeString(leaf,
                String.format(java.util.Locale.ROOT, pom, "app", parent.replace("<version>1", "<version>2") + imports));
        var mismatch = new ProjectGraph();
        new PomParser().parse(root, mismatch);
        assertNull(org.apache.camel.kit.graph.ProjectDiscovery.discover(mismatch).platformBomVersion());
    }

    @Test
    void recordsEffectiveCamelVersionPerApplicationWhenInheritedOrOverridden(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <properties><camel.version>3.22.0</camel.version></properties>
                </project>
                """);
        String child = """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent>
                  <artifactId>%s</artifactId><version>1</version>%s
                </project>
                """;
        Path legacy = Files.createDirectories(root.resolve("legacy")).resolve("pom.xml");
        Files.writeString(legacy, String.format(java.util.Locale.ROOT, child, "legacy", ""));
        Path modern = Files.createDirectories(root.resolve("modern")).resolve("pom.xml");
        Files.writeString(modern,
                String.format(java.util.Locale.ROOT, child, "modern",
                        "<properties><camel.version>4.12.0</camel.version></properties>"));

        ProjectGraph local = new ProjectGraph();
        new PomParser().parse(root, local);

        assertEquals("3.22.0", local.getNode("maven-camel-version:legacy/pom.xml:property camel.version")
                .properties().get("version"));
        assertEquals("4.12.0", local.getNode("maven-camel-version:modern/pom.xml:property camel.version")
                .properties().get("version"));
    }

    @Test
    void resolvesInheritedManagedCamelDependencyWithConsumingModuleProperties(@TempDir Path root) throws Exception {
        Path modernParent = Files.createDirectories(root.resolve("modern-parent")).resolve("pom.xml");
        Files.writeString(modernParent, """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>modern-platform</artifactId><version>1</version><packaging>pom</packaging>
                  <properties><camel.version>3.20.0</camel.version></properties>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                    <version>${camel.version}</version>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);
        Path legacyParent = Files.createDirectories(root.resolve("legacy-parent")).resolve("pom.xml");
        Files.writeString(legacyParent, """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>legacy-platform</artifactId><version>1</version><packaging>pom</packaging>
                  <properties><camel.version>4.12.0</camel.version></properties>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                    <version>${camel.version}</version>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);
        String child = """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>%s-platform</artifactId><version>1</version>
                    <relativePath>../%s-parent/pom.xml</relativePath></parent>
                  <artifactId>%s</artifactId><version>1</version>
                  <properties><camel.version>%s</camel.version></properties>
                  <dependencies><dependency><groupId>org.apache.camel</groupId>
                    <artifactId>camel-main</artifactId></dependency></dependencies>
                </project>
                """;
        Files.writeString(Files.createDirectories(root.resolve("modern")).resolve("pom.xml"),
                String.format(java.util.Locale.ROOT, child, "modern", "modern", "modern", "4.12.0"));
        Files.writeString(Files.createDirectories(root.resolve("legacy")).resolve("pom.xml"),
                String.format(java.util.Locale.ROOT, child, "legacy", "legacy", "legacy", "3.20.0"));

        ProjectGraph graph = new ProjectGraph();
        new PomParser().parse(root, graph);

        assertEquals("4.12.0", graph.getNode("maven-camel-version:modern/pom.xml:dependency camel-main")
                .properties().get("version"));
        assertEquals("3.20.0", graph.getNode("maven-camel-version:legacy/pom.xml:dependency camel-main")
                .properties().get("version"));
    }

    @Test
    void recordsInheritedSpringBootBomVersionForStarterOnlyApplication(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>4.22.1</version>
                    <type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);
        Path appPom = Files.createDirectories(root.resolve("app")).resolve("pom.xml");
        Files.writeString(appPom, """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent>
                  <artifactId>spring-app</artifactId>
                  <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                    <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies>
                </project>
                """);

        ProjectGraph graph = new ProjectGraph();
        new PomParser().parse(root, graph);

        var evidence = graph.getNode("maven-camel-version:app/pom.xml:dependency camel-spring-boot-starter");
        assertNotNull(evidence);
        assertEquals("4.22.1", evidence.properties().get("version"));
    }

    @Test
    void keepsRedHatStarterPlatformVersionSeparateFromCamelCoreVersion(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>redhat-app</artifactId><version>1</version>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>com.redhat.camel.springboot.platform</groupId>
                    <artifactId>camel-spring-boot-bom</artifactId><version>4.14.4.redhat-00010</version>
                    <type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                  <dependencies>
                    <dependency><groupId>org.apache.camel.springboot</groupId>
                      <artifactId>camel-spring-boot-starter</artifactId></dependency>
                    <dependency><groupId>org.apache.camel</groupId>
                      <artifactId>camel-core-engine</artifactId><version>4.14.4.redhat-00008</version></dependency>
                  </dependencies>
                </project>
                """);

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(root, discovered);

        var starter = discovered.getNode(
                "maven-camel-version:pom.xml:dependency camel-spring-boot-starter");
        assertNotNull(starter);
        assertEquals("camel-starter-version-evidence", starter.properties().get("kind"));
        assertEquals("4.14.4.redhat-00010", starter.properties().get("version"));
        assertEquals("4.14.4.redhat-00008", org.apache.camel.kit.graph.ProjectDiscovery.discover(discovered)
                .camelVersion());
    }

    @Test
    void unversionedCoreTakesItsVersionFromTheCamelBomInEitherImportOrder(@TempDir Path root) throws Exception {
        String starterBom = """
                <dependency><groupId>org.apache.camel.springboot</groupId>
                  <artifactId>camel-spring-boot-bom</artifactId><version>4.14.4.redhat-00010</version>
                  <type>pom</type><scope>import</scope></dependency>
                """;
        String coreBom = """
                <dependency><groupId>org.apache.camel</groupId>
                  <artifactId>camel-bom</artifactId><version>4.14.4.redhat-00008</version>
                  <type>pom</type><scope>import</scope></dependency>
                """;
        // Maven resolves each unversioned dependency from the BOM that manages its coordinates, so neither the core
        // nor the starter version may depend on which BOM the POM imports first.
        var importOrders = java.util.Map.of("starter-first", starterBom + coreBom, "core-first", coreBom + starterBom);
        for (var order : importOrders.entrySet()) {
            String imports = order.getValue();
            Path project = Files.createDirectories(root.resolve(order.getKey()));
            Files.writeString(project.resolve("pom.xml"), """
                    <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                      <artifactId>redhat-app</artifactId><version>1</version>
                      <dependencyManagement><dependencies>IMPORTS_PLACEHOLDER</dependencies></dependencyManagement>
                      <dependencies>
                        <dependency><groupId>org.apache.camel</groupId>
                          <artifactId>camel-core-engine</artifactId></dependency>
                        <dependency><groupId>org.apache.camel.springboot</groupId>
                          <artifactId>camel-spring-boot-starter</artifactId></dependency>
                      </dependencies>
                    </project>
                    """.replace("IMPORTS_PLACEHOLDER", imports));

            ProjectGraph discovered = new ProjectGraph();
            new PomParser().parse(project, discovered);

            var core = discovered.getNode("maven-camel-version:pom.xml:dependency camel-core-engine");
            assertNotNull(core, order.getKey());
            assertEquals("4.14.4.redhat-00008", core.properties().get("version"), order.getKey());
            assertEquals("camel-version-evidence", core.properties().get("kind"), order.getKey());

            var starter = discovered.getNode("maven-camel-version:pom.xml:dependency camel-spring-boot-starter");
            assertNotNull(starter, order.getKey());
            assertEquals("4.14.4.redhat-00010", starter.properties().get("version"), order.getKey());
            assertEquals("camel-starter-version-evidence", starter.properties().get("kind"), order.getKey());

            var discovery = org.apache.camel.kit.graph.ProjectDiscovery.discover(discovered);
            assertEquals("4.14.4.redhat-00008", discovery.camelVersion(), order.getKey());
            assertFalse(discovery.hasConflict(), order.getKey());
        }
    }

    @Test
    void pomProvenanceUsesTheSharedRelativeFileNameForEveryModule(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <properties><boot.framework>2.7.0</boot.framework></properties>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.springframework.boot</groupId><artifactId>spring-boot-dependencies</artifactId>
                    <version>${boot.framework}</version><type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);
        Path app = Files.createDirectories(root.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>application</artifactId>
                  <properties><boot.framework>2.7.6</boot.framework></properties>
                </project>
                """);

        ProjectGraph discovered = new ProjectGraph();
        PomParser parser = new PomParser();
        parser.parse(root, discovered);

        // The ancestry lookups in init rebuild a POM name from the project root, so the parser must record the same
        // representation the rest of the graph uses. Path.toString() alone separates with a backslash on Windows.
        var scanned = parser.scannedFiles(root);
        assertTrue(scanned.contains("app/pom.xml"), scanned::toString);
        for (var node : discovered.getNodes().values()) {
            String file = node.properties().get("file");
            if (file != null) {
                assertFalse(file.contains("\\"), () -> "POM provenance must not use a platform separator: " + node);
                assertTrue(scanned.contains(file), () -> "Unknown POM provenance " + file + " in " + node);
            }
        }
        assertNotNull(discovered.getNode("maven-parent:app/pom.xml:example:platform"));
        assertNotNull(discovered.getNode(
                "maven-managed:pom.xml:org.springframework.boot:spring-boot-dependencies"));
    }

    @Test
    void aParentsDirectManagementWinsOverABomImportedByTheChild(@TempDir Path root) throws Exception {
        // Maven assembles inheritance before importing dependency management and keeps keys that are already
        // present, so the parent's direct entry decides the version even though the child imports a Camel BOM.
        assertManagedCoreVersion(root.resolve("parent-newer"), "4.22.1", "", "3.20.0", "4.22.1");
        assertManagedCoreVersion(root.resolve("parent-older"), "3.20.0", "", "4.22.1", "3.20.0");
    }

    @Test
    void aParentsTestArtifactDoesNotPinTheOrdinaryApplicationJar(@TempDir Path root) throws Exception {
        // Maven keys dependency management on groupId:artifactId:type:classifier, so neither of these manages the
        // plain JAR and the version comes from the BOM the child imports.
        assertManagedCoreVersion(root.resolve("classifier"), "4.22.1", "<classifier>tests</classifier>",
                "3.20.0", "3.20.0");
        assertManagedCoreVersion(root.resolve("test-jar"), "4.22.1", "<type>test-jar</type>", "3.20.0", "3.20.0");
        assertManagedCoreVersion(root.resolve("classifier-reversed"), "3.20.0", "<classifier>tests</classifier>",
                "4.22.1", "4.22.1");
    }

    private static void assertManagedCoreVersion(
            Path project, String parentManagedVersion, String parentArtifactKind, String childBomVersion,
            String expected)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-core-engine</artifactId>
                    <version>PARENT_PLACEHOLDER</version>KIND_PLACEHOLDER
                  </dependency></dependencies></dependencyManagement>
                </project>
                """.replace("PARENT_PLACEHOLDER", parentManagedVersion).replace("KIND_PLACEHOLDER",
                parentArtifactKind));
        Path app = Files.createDirectories(project.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>application</artifactId>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                    <version>CHILD_PLACEHOLDER</version><type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                  <dependencies><dependency><groupId>org.apache.camel</groupId>
                    <artifactId>camel-core-engine</artifactId></dependency></dependencies>
                </project>
                """.replace("CHILD_PLACEHOLDER", childBomVersion));

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(project, discovered);

        var core = discovered.getNode("maven-camel-version:app/pom.xml:dependency camel-core-engine");
        assertNotNull(core, project::toString);
        assertEquals(expected, core.properties().get("version"), project::toString);
    }

    @Test
    void aDependencyNamedThroughPropertiesMatchesTheSameManagementAsLiteralCoordinates(@TempDir Path root)
            throws Exception {
        // Maven interpolates the coordinates before it matches dependency management, so writing the same
        // dependency through properties cannot change which declaration pins it.
        for (String versions : java.util.List.of("3.20.0/4.22.1", "4.22.1/3.20.0")) {
            String managedVersion = versions.split("/")[0];
            String bomVersion = versions.split("/")[1];
            String literal = coordinateEvidence(root.resolve("literal" + managedVersion), managedVersion, bomVersion,
                    "<groupId>org.apache.camel</groupId><artifactId>camel-core-engine</artifactId>", "");
            String byProperty = coordinateEvidence(root.resolve("property" + managedVersion), managedVersion,
                    bomVersion, "<groupId>${core.group}</groupId><artifactId>${core.artifact}</artifactId>",
                    "<core.group>org.apache.camel</core.group>"
                                                                                                             + "<core.artifact>camel-core-engine</core.artifact>");
            assertEquals(managedVersion, literal, versions);
            assertEquals(literal, byProperty, "Property-based coordinates must resolve like literal ones: " + versions);
        }
    }

    /** Parse a child whose unversioned Camel dependency is pinned by its parent, and return the version evidence. */
    private static String coordinateEvidence(
            Path project, String parentManagedVersion, String childBomVersion, String coordinates,
            String childProperties)
            throws Exception {
        return coordinateEvidence(project, "example", parentManagedVersion, childBomVersion, coordinates,
                childProperties);
    }

    /** The same, with the reactor's own group ID chosen by the caller so a module can name itself. */
    private static String coordinateEvidence(
            Path project, String projectGroup, String parentManagedVersion, String childBomVersion,
            String coordinates, String childProperties)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>GROUP_PLACEHOLDER</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-core-engine</artifactId>
                    <version>PARENT_PLACEHOLDER</version>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """.replace("GROUP_PLACEHOLDER", projectGroup)
                .replace("PARENT_PLACEHOLDER", parentManagedVersion));
        Path app = Files.createDirectories(project.resolve("app"));
        Files.writeString(app.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>GROUP_PLACEHOLDER</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>application</artifactId>
                  <properties>PROPERTIES_PLACEHOLDER</properties>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId>
                    <version>CHILD_PLACEHOLDER</version><type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                  <dependencies><dependency>COORDINATES_PLACEHOLDER</dependency></dependencies>
                </project>
                """.replace("GROUP_PLACEHOLDER", projectGroup)
                .replace("CHILD_PLACEHOLDER", childBomVersion)
                .replace("PROPERTIES_PLACEHOLDER", childProperties)
                .replace("COORDINATES_PLACEHOLDER", coordinates));

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(project, discovered);

        var core = discovered.getNode("maven-camel-version:app/pom.xml:dependency camel-core-engine");
        assertNotNull(core, () -> "No evidence recorded for " + project + ": " + discovered.getNodes().keySet());
        return core.properties().get("version");
    }

    @Test
    void anInheritedBomKeepsTheVersionExpressionAlongsideTheDeclaringPomsValue(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <properties><boot.framework>2.7.0</boot.framework></properties>
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.springframework.boot</groupId><artifactId>spring-boot-dependencies</artifactId>
                    <version>${boot.framework}</version><type>pom</type><scope>import</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(root, discovered);

        var bom = discovered.getNode("maven-managed:pom.xml:org.springframework.boot:spring-boot-dependencies");
        assertNotNull(bom);
        assertEquals("2.7.0", bom.properties().get("version"));
        // An inheriting module may override boot.framework, so the declaration is kept for re-resolution.
        assertEquals("${boot.framework}", bom.properties().get("versionExpression"));
    }

    @Test
    void aReactorModuleKeepsItsPomWhenASiblingDependsOnIt(@TempDir Path root) throws Exception {
        // A dependency on a sibling resolves to the same node id as that sibling's own project node, which is the
        // only one carrying the POM path migration source selection reads. The consumer sits once before and once
        // after the producer in scan order, because losing the richer node depends on which POM is parsed last.
        for (String consumer : java.util.List.of("aardvark-billing", "zulu-billing")) {
            ProjectGraph discovered = reactorWhereOneModuleDependsOnAnother(root.resolve(consumer), consumer);

            var orders = discovered.getNode("maven:example:orders");
            assertNotNull(orders, () -> consumer + ": " + discovered.getNodes().keySet());
            assertEquals("orders/pom.xml", orders.properties().get("file"), consumer);
            assertEquals("jar", orders.properties().get("packaging"), consumer);
            // The edge has to carry the scope: the node it points at is the sibling module's own, which
            // describes that module rather than how this consumer depends on it.
            assertTrue(discovered.getEdges().stream()
                    .anyMatch(edge -> edge.type().equals(EdgeType.DEPENDS_ON)
                            && edge.from().equals("maven:example:billing")
                            && edge.to().equals("maven:example:orders")
                            && "test".equals(edge.properties().get("scope"))),
                    () -> consumer + " must still record the dependency edge, at its declared scope");
            // The modules are on different Camel versions, so only the producer's own evidence can select it.
            assertEquals("3.20.0",
                    discovered.getNode("maven-camel-version:orders/pom.xml:dependency camel-core")
                            .properties().get("version"),
                    consumer);
        }
    }

    @Test
    void aDependencyEdgeCarriesTheScopeMavenResolves(@TempDir Path root) throws Exception {
        // Maven interpolates a declared scope and, when the dependency omits one, takes it from the matching
        // managed declaration before the compile default applies. Only the resolved value means anything to a
        // consumer of the graph, so neither a property reference nor a silent compile may stand in for it.
        assertSiblingScope(root.resolve("literal"), "", "<scope>test</scope>", null, "test");
        assertSiblingScope(root.resolve("property"), "<sibling.scope>test</sibling.scope>",
                "<scope>${sibling.scope}</scope>", null, "test");
        assertSiblingScope(root.resolve("managed"), "", "", "test", "test");

        assertSiblingScope(root.resolve("default"), "", "", null, "compile");
        assertSiblingScope(root.resolve("managed-compile"), "", "", "compile", "compile");
        // An expression nothing defines is not a scope. Recording it verbatim would make every consumer parse it.
        assertSiblingScope(root.resolve("undefined"), "", "<scope>${nowhere.scope}</scope>", null, "compile");
    }

    @Test
    void aDependencyVersionWrittenAsAPropertyIsRecordedResolved(@TempDir Path root) throws Exception {
        // The node's version is compared against literal versions, so an expression there matches nothing. A
        // dependency that states no version keeps the marker consumers already read as "this POM did not pin it".
        Files.writeString(root.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>app</artifactId><version>1</version>
                  <properties><lib.version>9.9.9</lib.version></properties>
                  <dependencies>
                    <dependency><groupId>org.other</groupId><artifactId>lib</artifactId>
                      <version>${lib.version}</version></dependency>
                    <dependency><groupId>org.other</groupId><artifactId>unpinned</artifactId></dependency>
                  </dependencies>
                </project>
                """);

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(root, discovered);

        assertEquals("9.9.9", discovered.getNode("maven:org.other:lib").properties().get("version"));
        assertEquals("managed", discovered.getNode("maven:org.other:unpinned").properties().get("version"));
    }

    @Test
    void theNearestDeclarationOfAManagementKeyDecidesTheScope(@TempDir Path root) throws Exception {
        // Maven keeps the nearest declaration of a management key. A child that redeclares the key without a scope
        // therefore gets the compile default; only a child that leaves the key alone inherits the parent's scope.
        assertInheritedScope(root.resolve("redeclared"), "<version>1</version>", "compile");
        assertInheritedScope(root.resolve("untouched"), null, "test");
        assertInheritedScope(root.resolve("redeclared-test"), "<version>1</version><scope>test</scope>", "test");
    }

    /** A parent managing example:orders at test scope, with the child optionally redeclaring that same key. */
    private static void assertInheritedScope(Path project, String childManagement, String expected) throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <modules><module>orders</module><module>billing</module></modules>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId><version>1</version><scope>test</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);
        writeChildModule(project.resolve("orders"), "orders", "");
        writeChildModule(project.resolve("billing"), "billing", childManagement == null
                ? ""
                : "<dependencyManagement><dependencies><dependency><groupId>example</groupId>"
                  + "<artifactId>orders</artifactId>" + childManagement
                  + "</dependency></dependencies></dependencyManagement>");

        assertEquals(expected, siblingEdgeScope(project), project::toString);
    }

    @Test
    void aBomImportedFromTheWorkspaceSuppliesTheScope(@TempDir Path root) throws Exception {
        // The consumer neither declares nor manages the scope itself: it imports a BOM that is a module of this
        // same reactor, so the BOM's own declaration is the one Maven applies.
        assertImportedBomScope(root.resolve("test-bom"), "<scope>test</scope>", "test");
        assertImportedBomScope(root.resolve("compile-bom"), "<scope>compile</scope>", "compile");
        // A BOM that says nothing about the key leaves Maven's default in place.
        assertImportedBomScope(root.resolve("silent-bom"), "", "compile");
    }

    @Test
    void aScopedModuleResolvesAgainstTheReactorThatAggregatesIt(@TempDir Path root) throws Exception {
        // Only one module of the reactor is scanned, with the reactor named as the resolution root. Maven builds
        // that module as part of the reactor, so the BOM a sibling publishes still applies. Aggregation alone is
        // enough: a module the root lists in <modules> but that declares no <parent> has nothing of its own
        // pointing upwards, and scanning it in isolation would otherwise see no reactor at all.
        for (boolean inherits : java.util.List.of(true, false)) {
            String shape = inherits ? "inheriting the root" : "aggregated without inheritance";
            Path reactor = writeImportingReactor(root.resolve("test-" + inherits), "<scope>test</scope>", inherits);
            assertEquals("test", scopedSiblingEdgeScope(reactor), shape);

            Path control
                    = writeImportingReactor(root.resolve("compile-" + inherits), "<scope>compile</scope>", inherits);
            assertEquals("compile", scopedSiblingEdgeScope(control), shape);
        }
    }

    @Test
    void aParentInASiblingDirectoryDeclaresTheReactorItsChildBelongsTo(@TempDir Path root) throws Exception {
        // build-parent/, billing/ and bom/ sit side by side. No enclosing directory aggregates anything: the POM
        // that declares the reactor is the parent billing names by relative path, and Maven builds both projects.
        for (String scope : java.util.List.of("test", "compile")) {
            Path workspace = writeSiblingParentReactor(root.resolve("declared-" + scope), scope, true);
            assertEquals(scope, scopedSiblingEdgeScope(workspace), "declared by the parent");
        }

        // Control: the same parent, no longer listing billing. It is then only an inherited POM, and the BOM
        // module beside it is not a sibling of anything the selected project belongs to.
        Path stranger = writeSiblingParentReactor(root.resolve("not-declared"), "test", false);
        assertEquals("compile", scopedSiblingEdgeScope(stranger), "a parent that aggregates nothing here");
    }

    /**
     * A checkout whose projects sit side by side: {@code build-parent} declares the reactor by relative module paths,
     * {@code bom} manages the sibling dependency, and {@code billing} inherits the parent and imports it.
     */
    private static Path writeSiblingParentReactor(Path workspace, String bomScope, boolean parentDeclaresBilling)
            throws Exception {
        Files.createDirectories(workspace);
        // The workspace root aggregates nothing; only the parent beside the modules does.
        Files.writeString(workspace.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>checkout</artifactId><version>1</version><packaging>pom</packaging>
                </project>
                """);
        Files.writeString(Files.createDirectories(workspace.resolve("build-parent")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <modules>BILLING_PLACEHOLDER<module>../bom</module></modules>
                </project>
                """.replace("BILLING_PLACEHOLDER", parentDeclaresBilling ? "<module>../billing</module>" : ""));
        Files.writeString(Files.createDirectories(workspace.resolve("bom")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../build-parent/pom.xml</relativePath></parent>
                  <artifactId>scope-rules</artifactId><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId><version>1</version><scope>SCOPE_PLACEHOLDER</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """.replace("SCOPE_PLACEHOLDER", bomScope));
        Files.writeString(Files.createDirectories(workspace.resolve("billing")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../build-parent/pom.xml</relativePath></parent>
                  <artifactId>billing</artifactId>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>scope-rules</artifactId><version>1</version>
                    <type>pom</type><scope>import</scope></dependency></dependencies></dependencyManagement>
                  <dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId></dependency></dependencies>
                </project>
                """);
        return workspace;
    }

    @Test
    void aModulePathResolvesAPropertyAParentDeclaresInADefaultProfile(@TempDir Path root) throws Exception {
        // The aggregator writes <module>${app.dir}</module> and the value is declared by its own parent, in a
        // profile marked activeByDefault. Maven applies it to the aggregator before it reads the module list.
        for (boolean inProfile : java.util.List.of(true, false)) {
            Path workspace = writeInheritedPropertyReactor(root.resolve("profile-" + inProfile), inProfile);
            assertEquals("test", scopedSiblingEdgeScope(workspace),
                    inProfile ? "declared in the parent's default profile" : "declared in the parent's properties");
        }
    }

    /**
     * A reactor whose root names its application module through {@code ${app.dir}}, a property its own parent declares
     * — in an {@code activeByDefault} profile, or in its ordinary properties.
     */
    private static Path writeInheritedPropertyReactor(Path workspace, boolean inProfile) throws Exception {
        Files.createDirectories(workspace);
        Files.writeString(workspace.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>settings</artifactId><version>1</version>
                    <relativePath>build-settings/pom.xml</relativePath></parent>
                  <artifactId>platform</artifactId><packaging>pom</packaging>
                  <modules><module>${app.dir}</module><module>bom</module></modules>
                </project>
                """);
        Files.writeString(Files.createDirectories(workspace.resolve("build-settings")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>settings</artifactId><version>1</version><packaging>pom</packaging>
                  DECLARATION_PLACEHOLDER
                </project>
                """.replace("DECLARATION_PLACEHOLDER", inProfile
                ? "<profiles><profile><id>layout</id>"
                  + "<activation><activeByDefault>true</activeByDefault></activation>"
                  + "<properties><app.dir>billing</app.dir></properties></profile></profiles>"
                : "<properties><app.dir>billing</app.dir></properties>"));
        Files.writeString(Files.createDirectories(workspace.resolve("bom")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent>
                  <artifactId>scope-rules</artifactId><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId><version>1</version><scope>test</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """);
        Files.writeString(Files.createDirectories(workspace.resolve("billing")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>billing</artifactId>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>scope-rules</artifactId><version>1</version>
                    <type>pom</type><scope>import</scope></dependency></dependencies></dependencyManagement>
                  <dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId></dependency></dependencies>
                </project>
                """);
        return workspace;
    }

    @Test
    void theLastDefaultProfileToSetAPropertyIsTheOneMavenLeavesInTheEffectivePom(@TempDir Path root)
            throws Exception {
        // Two profiles are active by default and both set the same property. Maven applies them in declaration
        // order, so the later one wins; reading them the other way round silently inverts the managed scope.
        assertEquals("test", profileOrderedScope(root.resolve("compile-then-test"), "compile", "test"));
        assertEquals("compile", profileOrderedScope(root.resolve("test-then-compile"), "test", "compile"));
    }

    /**
     * The scope billing ends up with when the reactor parent manages it as {@code ${orders.scope}} and two
     * default-active profiles set that property in turn.
     */
    private static String profileOrderedScope(Path project, String firstProfile, String secondProfile)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <modules><module>orders</module><module>billing</module></modules>
                  <profiles>
                    <profile><id>first</id>
                      <activation><activeByDefault>true</activeByDefault></activation>
                      <properties><orders.scope>FIRST_PLACEHOLDER</orders.scope></properties></profile>
                    <profile><id>second</id>
                      <activation><activeByDefault>true</activeByDefault></activation>
                      <properties><orders.scope>SECOND_PLACEHOLDER</orders.scope></properties></profile>
                  </profiles>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId><version>1</version><scope>${orders.scope}</scope>
                  </dependency></dependencies></dependencyManagement>
                </project>
                """.replace("FIRST_PLACEHOLDER", firstProfile).replace("SECOND_PLACEHOLDER", secondProfile));
        writeChildModule(project.resolve("orders"), "orders", "");
        writeChildModule(project.resolve("billing"), "billing", "");
        return siblingEdgeScope(project);
    }

    /** The scope billing records for orders when billing alone is scanned, resolved against the whole reactor. */
    private static String scopedSiblingEdgeScope(Path reactor) {
        ProjectGraph discovered = new ProjectGraph();
        new PomParser().withMavenResolutionRoot(reactor).parse(reactor.resolve("billing"), discovered);
        return discovered.getEdges().stream()
                .filter(edge -> edge.type().equals(EdgeType.DEPENDS_ON)
                        && edge.to().equals("maven:example:orders"))
                .map(edge -> edge.properties().get("scope"))
                .findFirst()
                .orElse(null);
    }

    private static void assertImportedBomScope(Path project, String bomScope, String expected) throws Exception {
        writeImportingReactor(project, bomScope, true);
        assertEquals(expected, siblingEdgeScope(project), project::toString);
    }

    /**
     * A reactor whose "billing" module imports the BOM module beside it for the scope of its "orders" dependency. When
     * billingInheritsRoot is false that module declares its own coordinates and no {@code <parent>}; the root still
     * aggregates it, which is all Maven needs to build it as part of the reactor.
     */
    private static Path writeImportingReactor(Path project, String bomScope, boolean billingInheritsRoot)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <modules><module>bom</module><module>orders</module><module>billing</module></modules>
                </project>
                """);
        Path bom = Files.createDirectories(project.resolve("bom"));
        Files.writeString(bom.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent>
                  <artifactId>scope-rules</artifactId><packaging>pom</packaging>
                  <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                    <artifactId>orders</artifactId><version>1</version>BOM_SCOPE_PLACEHOLDER
                  </dependency></dependencies></dependencyManagement>
                </project>
                """.replace("BOM_SCOPE_PLACEHOLDER", bomScope));
        writeChildModule(project.resolve("orders"), "orders", "");
        writeChildModule(project.resolve("billing"), "billing",
                "<dependencyManagement><dependencies><dependency><groupId>example</groupId>"
                                                                + "<artifactId>scope-rules</artifactId><version>1</version>"
                                                                + "<type>pom</type><scope>import</scope>"
                                                                + "</dependency></dependencies></dependencyManagement>",
                billingInheritsRoot);
        return project;
    }

    private static void writeChildModule(Path module, String name, String management) throws Exception {
        writeChildModule(module, name, management, true);
    }

    /** A reactor module, inheriting the root POM or not; "billing" depends on "orders" without a scope. */
    private static void writeChildModule(Path module, String name, String management, boolean inheritsRoot)
            throws Exception {
        Files.createDirectories(module);
        Files.writeString(module.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  COORDINATES_PLACEHOLDER
                  MANAGEMENT_PLACEHOLDER
                  DEPENDENCIES_PLACEHOLDER
                </project>
                """.replace("COORDINATES_PLACEHOLDER", inheritsRoot
                ? "<parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>"
                  + "<relativePath>../pom.xml</relativePath></parent>"
                  + "<artifactId>" + name + "</artifactId>"
                : "<groupId>example</groupId><artifactId>" + name + "</artifactId><version>1</version>")
                .replace("MANAGEMENT_PLACEHOLDER", management)
                .replace("DEPENDENCIES_PLACEHOLDER", "billing".equals(name)
                        ? "<dependencies><dependency><groupId>example</groupId>"
                          + "<artifactId>orders</artifactId></dependency></dependencies>"
                        : ""));
    }

    /** The scope on the DEPENDS_ON edge from billing to orders in a parsed reactor. */
    private static String siblingEdgeScope(Path project) {
        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(project, discovered);
        return discovered.getEdges().stream()
                .filter(edge -> edge.type().equals(EdgeType.DEPENDS_ON)
                        && edge.from().equals("maven:example:billing")
                        && edge.to().equals("maven:example:orders"))
                .map(edge -> edge.properties().get("scope"))
                .findFirst()
                .orElse(null);
    }

    private static void assertSiblingScope(
            Path project, String consumerProperties, String declaredScope, String managedScope, String expected)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <modules><module>orders</module><module>billing</module></modules>
                </project>
                """);
        Path orders = Files.createDirectories(project.resolve("orders"));
        Files.writeString(orders.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>orders</artifactId>
                </project>
                """);
        Path billing = Files.createDirectories(project.resolve("billing"));
        Files.writeString(billing.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>billing</artifactId>
                  <properties>PROPERTIES_PLACEHOLDER</properties>
                  MANAGEMENT_PLACEHOLDER
                  <dependencies><dependency><groupId>example</groupId><artifactId>orders</artifactId>
                    <version>1</version>SCOPE_PLACEHOLDER</dependency></dependencies>
                </project>
                """.replace("PROPERTIES_PLACEHOLDER", consumerProperties)
                .replace("MANAGEMENT_PLACEHOLDER", managedScope == null
                        ? ""
                        : "<dependencyManagement><dependencies><dependency><groupId>example</groupId>"
                          + "<artifactId>orders</artifactId><version>1</version><scope>" + managedScope
                          + "</scope></dependency></dependencies></dependencyManagement>")
                .replace("SCOPE_PLACEHOLDER", declaredScope));

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(project, discovered);

        String scope = discovered.getEdges().stream()
                .filter(edge -> edge.type().equals(EdgeType.DEPENDS_ON)
                        && edge.from().equals("maven:example:billing")
                        && edge.to().equals("maven:example:orders"))
                .map(edge -> edge.properties().get("scope"))
                .findFirst()
                .orElse(null);
        assertEquals(expected, scope, project::toString);
    }

    /** A two-module reactor where the consumer names the producer through a property, as Maven allows. */
    private static ProjectGraph reactorWhereOneModuleDependsOnAnother(Path project, String consumerDirectory)
            throws Exception {
        Files.createDirectories(project);
        Files.writeString(project.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                  <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                  <properties><company.group>example</company.group></properties>
                  <modules><module>orders</module><module>CONSUMER_PLACEHOLDER</module></modules>
                </project>
                """.replace("CONSUMER_PLACEHOLDER", consumerDirectory));
        Path orders = Files.createDirectories(project.resolve("orders"));
        Files.writeString(orders.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>orders</artifactId>
                  <dependencies><dependency><groupId>org.apache.camel</groupId>
                    <artifactId>camel-core</artifactId><version>3.20.0</version></dependency></dependencies>
                </project>
                """);
        Path consumer = Files.createDirectories(project.resolve(consumerDirectory));
        Files.writeString(consumer.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>billing</artifactId>
                  <dependencies>
                    <dependency><groupId>${company.group}</groupId><artifactId>orders</artifactId>
                      <version>1</version><scope>test</scope></dependency>
                    <dependency><groupId>org.apache.camel</groupId><artifactId>camel-core</artifactId>
                      <version>4.22.1</version></dependency>
                  </dependencies>
                </project>
                """);

        ProjectGraph discovered = new ProjectGraph();
        new PomParser().parse(project, discovered);
        return discovered;
    }

    @Test
    void aDependencyOnTheProjectsOwnGroupResolvesThroughMavensBuiltInProperty(@TempDir Path root) throws Exception {
        // ${project.groupId} is never written in <properties>; Maven supplies it from the model. A module that
        // inherits org.apache.camel and names its own group that way still declares a Camel dependency, and only
        // the resolved group decides both that and which managed declaration pins it.
        for (String versions : java.util.List.of("3.20.0/4.22.1", "4.22.1/3.20.0")) {
            String managedVersion = versions.split("/")[0];
            String bomVersion = versions.split("/")[1];
            String literal = coordinateEvidence(root.resolve("literal" + managedVersion), "org.apache.camel",
                    managedVersion, bomVersion,
                    "<groupId>org.apache.camel</groupId><artifactId>camel-core-engine</artifactId>", "");
            String builtIn = coordinateEvidence(root.resolve("built-in" + managedVersion), "org.apache.camel",
                    managedVersion, bomVersion,
                    "<groupId>${project.groupId}</groupId><artifactId>camel-core-engine</artifactId>", "");
            assertEquals(managedVersion, literal, versions);
            assertEquals(literal, builtIn,
                    "${project.groupId} must resolve like the literal group: " + versions);
        }
    }
}
