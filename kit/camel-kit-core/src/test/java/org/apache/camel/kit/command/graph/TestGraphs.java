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
package org.apache.camel.kit.command.graph;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import org.apache.camel.kit.graph.GraphSerializer;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.EdgeType;
import org.apache.camel.kit.graph.model.GraphEdge;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

public final class TestGraphs {

    private TestGraphs() {
    }

    /**
     * Sample project: 2 routes, 4 endpoints, 3 artifacts (1 unused), 2 config props, 1 class, 1 resource.
     */
    public static ProjectGraph sampleProject() {
        ProjectGraph graph = new ProjectGraph();

        graph.addNode(new GraphNode(
                "route:order-process", NodeType.CAMEL_ROUTE,
                Map.of("name", "order-process", "from", "kafka:orders-in")));
        graph.addNode(new GraphNode(
                "route:order-validate", NodeType.CAMEL_ROUTE,
                Map.of("name", "order-validate", "from", "direct:validate")));

        graph.addNode(new GraphNode(
                "endpoint:direct:orders", NodeType.CAMEL_ENDPOINT,
                Map.of("uri", "direct:orders", "scheme", "direct")));
        graph.addNode(new GraphNode(
                "endpoint:kafka:orders-in", NodeType.CAMEL_ENDPOINT,
                Map.of("uri", "kafka:orders-in", "scheme", "kafka")));
        graph.addNode(new GraphNode(
                "endpoint:kafka:orders-out", NodeType.CAMEL_ENDPOINT,
                Map.of("uri", "kafka:orders-out", "scheme", "kafka")));
        graph.addNode(new GraphNode(
                "endpoint:log:processed", NodeType.CAMEL_ENDPOINT,
                Map.of("uri", "log:processed", "scheme", "log")));

        graph.addNode(new GraphNode(
                "maven:camel-kafka", NodeType.MAVEN_ARTIFACT,
                Map.of("artifactId", "camel-kafka", "version", "4.14.4")));
        graph.addNode(new GraphNode(
                "maven:camel-jdbc", NodeType.MAVEN_ARTIFACT,
                Map.of("artifactId", "camel-jdbc", "version", "4.14.4")));
        graph.addNode(new GraphNode(
                "maven:camel-core", NodeType.MAVEN_ARTIFACT,
                Map.of("artifactId", "camel-core", "version", "4.14.4")));

        graph.addNode(new GraphNode(
                "prop:app.kafka.topic", NodeType.CONFIG_PROPERTY,
                Map.of("key", "app.kafka.topic", "value", "orders")));
        graph.addNode(new GraphNode(
                "prop:app.kafka.group-id", NodeType.CONFIG_PROPERTY,
                Map.of("key", "app.kafka.group-id", "value", "order-service")));

        graph.addNode(new GraphNode(
                "class:OrderProcessor", NodeType.CLASS,
                Map.of("fqn", "com.example.OrderProcessor", "name", "OrderProcessor")));
        graph.addNode(new GraphNode(
                "resource:order-routes.camel.yaml", NodeType.RESOURCE_FILE,
                Map.of("path", "src/main/resources/camel/order-routes.camel.yaml")));

        graph.addEdge(new GraphEdge("route:order-process", "endpoint:kafka:orders-in", EdgeType.ROUTES_FROM, Map.of()));
        graph.addEdge(new GraphEdge("route:order-process", "endpoint:kafka:orders-out", EdgeType.ROUTES_TO, Map.of()));
        graph.addEdge(new GraphEdge("route:order-process", "endpoint:direct:orders", EdgeType.ROUTES_TO, Map.of()));
        graph.addEdge(new GraphEdge("route:order-validate", "endpoint:direct:orders", EdgeType.ROUTES_FROM, Map.of()));
        graph.addEdge(new GraphEdge("route:order-validate", "endpoint:log:processed", EdgeType.ROUTES_TO, Map.of()));
        graph.addEdge(
                new GraphEdge("endpoint:kafka:orders-in", "maven:camel-kafka", EdgeType.USES_COMPONENT, Map.of()));
        graph.addEdge(
                new GraphEdge("endpoint:kafka:orders-out", "maven:camel-kafka", EdgeType.USES_COMPONENT, Map.of()));
        graph.addEdge(new GraphEdge("prop:app.kafka.topic", "endpoint:kafka:orders-in", EdgeType.CONFIGURES, Map.of()));
        graph.addEdge(new GraphEdge("class:OrderProcessor", "route:order-process", EdgeType.PROCESSES, Map.of()));

        return graph;
    }

    public static Path writeToTempFile(ProjectGraph graph, Path dir) throws IOException {
        Path graphFile = dir.resolve("project-graph.json");
        GraphSerializer.write(graph, graphFile, dir.toAbsolutePath().toString());
        return graphFile;
    }
}
