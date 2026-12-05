package org.apache.camel.kit.packs.fuse;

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
}
