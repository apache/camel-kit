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

class XmlRouteParserTest {

    private static ProjectGraph graph;
    private static final Path TEST_PROJECT = Path.of("src/test/resources/testdata");

    @BeforeAll
    static void setUp() {
        graph = new ProjectGraph();
        new XmlRouteParser().parse(TEST_PROJECT, graph);
    }

    @Test
    void parsesXmlRoutes() {
        assertTrue(graph.hasNode("route:xmlFileRoute"));
        assertTrue(graph.hasNode("route:xmlSedaRoute"));
    }

    @Test
    void parsesFromEndpoint() {
        assertEquals("file:input",
                graph.getNode("route:xmlFileRoute").properties().get("fromUri"));
    }

    @Test
    void parsesToEndpoints() {
        assertTrue(graph.hasNode("endpoint:direct:enrichOrder"));
        assertTrue(graph.hasNode("endpoint:log:stored"));
    }

    @Test
    void createsRoutesFromEdge() {
        List<GraphEdge> routesFrom = graph.getOutgoingEdges("route:xmlFileRoute").stream()
                .filter(e -> e.type().equals(EdgeType.ROUTES_FROM))
                .toList();
        assertEquals(1, routesFrom.size());
        assertEquals("endpoint:file:input", routesFrom.get(0).to());
    }

    @Test
    void createsRoutesToEdge() {
        List<GraphEdge> routesTo = graph.getOutgoingEdges("route:xmlFileRoute").stream()
                .filter(e -> e.type().equals(EdgeType.ROUTES_TO))
                .toList();
        assertEquals(1, routesTo.size());
    }

    @Test
    void parsesEipProcessors() {
        List<GraphEdge> processors = graph.getOutgoingEdges("route:xmlFileRoute").stream()
                .filter(e -> e.type().equals(EdgeType.PROCESSES))
                .toList();
        assertTrue(processors.size() >= 1); // at least filter
    }

    @Test
    void rejectsDoctypeXml(@TempDir Path tempDir) throws Exception {
        Path route = tempDir.resolve("route.xml");
        Files.writeString(route, """
                <!DOCTYPE routes [
                  <!ENTITY xxe SYSTEM "file:///etc/passwd">
                ]>
                <routes xmlns="http://camel.apache.org/schema/spring">
                  <route id="unsafe">
                    <from uri="direct:start"/>
                    <to uri="log:&xxe;"/>
                  </route>
                </routes>
                """);
        XmlRouteParser parser = new XmlRouteParser();
        ProjectGraph graph = new ProjectGraph();

        parser.parseFiles(tempDir, List.of(route), graph);

        assertFalse(graph.hasNode("route:unsafe"));
        assertFalse(parser.warnings().isEmpty());
    }
}
