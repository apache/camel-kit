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
package org.apache.camel.kit.graph.parser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class YamlRouteParserTest {

    private static ProjectGraph graph;
    private static final Path TEST_PROJECT = Path.of("src/test/resources/testdata");

    @BeforeAll
    static void setUp() {
        graph = new ProjectGraph();
        new YamlRouteParser().parse(TEST_PROJECT, graph);
    }

    @Test
    void parsesYamlRoute() {
        assertTrue(graph.hasNode("route:yamlHttpRoute"));
    }

    @Test
    void parsesFromEndpoint() {
        assertEquals("platform-http:/api/orders",
                graph.getNode("route:yamlHttpRoute").properties().get("fromUri"));
    }

    @Test
    void parsesToEndpoints() {
        List<GraphEdge> routesTo = graph.getOutgoingEdges("route:yamlHttpRoute").stream()
                .filter(e -> e.type().equals(EdgeType.ROUTES_TO))
                .toList();
        assertEquals(1, routesTo.size());
        assertEquals("endpoint:direct:enrichOrder", routesTo.get(0).to());
    }

    @Test
    void parsesProcessors() {
        List<GraphEdge> processors = graph.getOutgoingEdges("route:yamlHttpRoute").stream()
                .filter(e -> e.type().equals(EdgeType.PROCESSES))
                .toList();
        assertTrue(processors.size() >= 1); // log step
    }

    @Test
    void parsesTopLevelFromWithoutRouteId(@TempDir Path tempDir) throws Exception {
        Path route = tempDir.resolve("top.camel.yaml");
        Files.writeString(route, """
                from:
                  uri: "direct:start"
                  steps:
                    - toD:
                        uri: "http://example.test/${body}"
                """);
        YamlRouteParser parser = new YamlRouteParser();
        ProjectGraph graph = new ProjectGraph();

        parser.parseFiles(tempDir, List.of(route), graph);

        assertTrue(graph.hasNode("route:top.camel.yaml#route-1"));
        assertTrue(graph.hasNode("endpoint:http://example.test/${body}"));
        assertEquals("http", graph.getNode("endpoint:http://example.test/${body}").properties().get("scheme"));
    }

    @Test
    void warnsOnRouteLevelSteps(@TempDir Path tempDir) throws Exception {
        Path route = tempDir.resolve("bad.camel.yaml");
        Files.writeString(route, """
                - route:
                    id: bad
                    from:
                      uri: "direct:start"
                    steps:
                      - to:
                          uri: "mock:out"
                """);
        YamlRouteParser parser = new YamlRouteParser();
        ProjectGraph graph = new ProjectGraph();

        parser.parseFiles(tempDir, List.of(route), graph);

        assertTrue(parser.warnings().stream().anyMatch(warning -> warning.contains("route-level steps")));
    }

    @Test
    void recordsYamlBeansAsBeanNodesWithoutTouchingClassNodes(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("beans.yaml"), """
                - beans:
                    - name: helper
                      type: x.Helper
                    - type: x.NoName
                - route:
                    id: r1
                    from:
                      uri: timer:t
                      steps:
                        - log: hi
                """);
        ProjectGraph beanGraph = new ProjectGraph();

        new YamlRouteParser().parse(root, beanGraph);

        GraphNode bean = beanGraph.getNode("yaml-bean:helper");
        assertNotNull(bean);
        assertEquals("true", bean.properties().get("bean"));
        assertEquals("x.Helper", bean.properties().get("type"));
        assertEquals("beans.yaml", bean.properties().get("file"));
        assertEquals(1, beanGraph.findByType(NodeType.CLASS).size(), "a bean without a name is skipped");
        assertTrue(beanGraph.hasNode("route:r1"), "routes next to beans are still parsed");
    }
}
