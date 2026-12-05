package org.apache.camel.kit.packs.biztalk;

import java.util.Map;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.adapter.biztalk.BizTalkGraphAdapter;
import org.apache.camel.kit.graph.model.GraphNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BizTalkMigrationPackTest {

    private BizTalkMigrationPack pack;

    @BeforeEach
    void setUp() {
        pack = new BizTalkMigrationPack();
    }

    @Test
    void detectSourceWithBizTalkOrchestration() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "biztalk-orchestration:OrderProcessing",
                BizTalkGraphAdapter.ORCHESTRATION,
                Map.of("name", "OrderProcessing")));

        assertEquals(0.4, pack.detectSource(graph));

        graph.addNode(new GraphNode(
                "biztalk-map:OrderToCanonical",
                BizTalkGraphAdapter.MAP,
                Map.of("name", "OrderToCanonical")));
        graph.addNode(new GraphNode(
                "biztalk-pipeline:ReceivePipeline",
                BizTalkGraphAdapter.PIPELINE,
                Map.of("name", "ReceivePipeline")));

        assertEquals(1.0, pack.detectSource(graph));
    }

    @Test
    void detectSourceWithBizTalkMap() {
        ProjectGraph graph = new ProjectGraph();
        graph.addNode(new GraphNode(
                "biztalk-map:OrderToCanonical",
                BizTalkGraphAdapter.MAP,
                Map.of("name", "OrderToCanonical")));

        assertEquals(0.3, pack.detectSource(graph));
    }

    @Test
    void emptyGraphReturnsZeroConfidence() {
        ProjectGraph graph = new ProjectGraph();
        assertEquals(0.0, pack.detectSource(graph));
    }
}
