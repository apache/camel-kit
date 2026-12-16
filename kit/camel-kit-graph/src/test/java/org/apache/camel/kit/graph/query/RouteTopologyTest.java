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
package org.apache.camel.kit.graph.query;

import java.nio.file.Path;
import java.util.List;

import org.apache.camel.kit.graph.GraphBuilder;
import org.apache.camel.kit.graph.ProjectGraph;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RouteTopologyTest {

    private static RouteTopology topology;

    @BeforeAll
    static void setUp() {
        ProjectGraph graph = new GraphBuilder().build(
                Path.of("src/test/resources/testdata"));
        topology = new RouteTopology(graph);
    }

    @Test
    void buildTopology() {
        var topo = topology.build();
        assertFalse(topo.isEmpty());
    }

    @Test
    void topologyContainsRoutes() {
        var topo = topology.build();
        assertTrue(topo.containsKey("processOrders") || topo.containsKey("enrichOrder")
                || topo.containsKey("xmlFileRoute"));
    }

    @Test
    void routeConnectionsIncludeScheme() {
        var topo = topology.build();
        // At least one connection should exist via direct or seda
        boolean hasConnection = topo.values().stream()
                .flatMap(List::stream)
                .anyMatch(conn -> "direct".equals(conn.scheme()) || "seda".equals(conn.scheme()));
        assertTrue(hasConnection);
    }
}
