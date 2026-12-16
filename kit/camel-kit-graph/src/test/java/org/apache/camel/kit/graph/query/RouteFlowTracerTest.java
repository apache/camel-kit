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

class RouteFlowTracerTest {

    private static RouteFlowTracer tracer;

    @BeforeAll
    static void setUp() {
        ProjectGraph graph = new GraphBuilder().build(
                Path.of("src/test/resources/testdata"));
        tracer = new RouteFlowTracer(graph);
    }

    @Test
    void traceFromRoute() {
        List<RouteFlowTracer.FlowStep> flow = tracer.trace("route:processOrders");
        assertFalse(flow.isEmpty());
        assertEquals("kafka:orders", flow.get(0).label());
    }

    @Test
    void traceFollowsDirectLinks() {
        List<RouteFlowTracer.FlowStep> flow = tracer.trace("route:processOrders");
        // processOrders -> to(direct:enrichOrder) -> enrichOrder route should be followed
        boolean reachesEnrichRoute = flow.stream()
                .anyMatch(step -> step.label().contains("enrichOrder"));
        assertTrue(reachesEnrichRoute);
    }

    @Test
    void traceFromEndpoint() {
        List<RouteFlowTracer.FlowStep> flow = tracer.traceFromEndpoint("endpoint:kafka:orders");
        assertFalse(flow.isEmpty());
    }

    @Test
    void traceDetectsCycles() {
        // Should not infinite-loop on circular routes
        List<RouteFlowTracer.FlowStep> flow = tracer.trace("route:processOrders");
        assertTrue(flow.size() < 100); // reasonable bound
    }
}
