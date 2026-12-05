package org.apache.camel.kit.packs.camel;

import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
}
