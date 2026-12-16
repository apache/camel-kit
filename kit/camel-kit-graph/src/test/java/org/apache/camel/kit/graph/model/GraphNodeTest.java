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

class GraphNodeTest {

    @Test
    void createClassNode() {
        GraphNode node = new GraphNode(
                "class:com.example.OrderRoute",
                NodeType.CLASS,
                Map.of("fqn", "com.example.OrderRoute",
                        "name", "OrderRoute",
                        "package", "com.example",
                        "file", "src/main/java/com/example/OrderRoute.java"));

        assertEquals("class:com.example.OrderRoute", node.id());
        assertEquals(NodeType.CLASS, node.type());
        assertEquals("OrderRoute", node.properties().get("name"));
    }

    @Test
    void createEndpointNode() {
        GraphNode node = new GraphNode(
                "endpoint:kafka:orders",
                NodeType.CAMEL_ENDPOINT,
                Map.of("uri", "kafka:orders", "component", "kafka", "scheme", "kafka"));

        assertEquals(NodeType.CAMEL_ENDPOINT, node.type());
        assertEquals("kafka", node.properties().get("component"));
    }

    @Test
    void nodeIdPrefix() {
        GraphNode node = new GraphNode("route:processOrders", NodeType.CAMEL_ROUTE, Map.of());
        assertTrue(node.id().startsWith("route:"));
    }
}
