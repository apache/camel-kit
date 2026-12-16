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
package org.apache.camel.kit.graph.model;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GraphEdgeTest {

    @Test
    void createSimpleEdge() {
        GraphEdge edge = new GraphEdge(
                "class:com.example.Foo",
                "class:com.example.Bar",
                EdgeType.EXTENDS,
                Map.of());

        assertEquals("class:com.example.Foo", edge.from());
        assertEquals("class:com.example.Bar", edge.to());
        assertEquals(EdgeType.EXTENDS, edge.type());
    }

    @Test
    void createEdgeWithProperties() {
        GraphEdge edge = new GraphEdge(
                "route:processOrders",
                "processor:processOrders:marshal:0",
                EdgeType.PROCESSES,
                Map.of("order", "0"));

        assertEquals("0", edge.properties().get("order"));
    }
}
