package org.apache.camel.kit.packs.mule;

import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.adapter.mule.MuleGraphAdapter;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MuleMigrationPackTest {

    private MuleMigrationPack pack;

    @BeforeEach
    void setUp() {
        pack = new MuleMigrationPack();
    }

    @Test
    void detectSourceWithMuleFlow() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "mule-flow:order-flow",
                MuleGraphAdapter.FLOW,
                Map.of("name", "order-flow")));

        assertEquals(0.5, pack.detectSource(graph));

        graph.addNode(new GraphNode(
                "maven-property:app.runtime",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "app.runtime", "value", "4.4.0")));

        assertEquals(1.0, pack.detectSource(graph));
    }

    @Test
    void detectVersionFromMuleProperty() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "maven-property:app.runtime",
                NodeType.CONFIG_PROPERTY,
                Map.of("name", "app.runtime", "value", "4.4.0")));

        assertEquals(Optional.of("4.x"), pack.detectVersion(graph));
    }
}
