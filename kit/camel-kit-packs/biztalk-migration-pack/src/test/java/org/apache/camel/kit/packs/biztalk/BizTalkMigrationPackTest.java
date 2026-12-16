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
