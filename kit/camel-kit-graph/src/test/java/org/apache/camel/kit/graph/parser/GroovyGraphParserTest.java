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

import java.nio.file.Path;
import java.util.List;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GroovyGraphParserTest {

    private static ProjectGraph graph;
    private static final Path TEST_PROJECT = Path.of("src/test/resources/testdata");

    @BeforeAll
    static void setUp() {
        graph = new ProjectGraph();
        new GroovyGraphParser().parse(TEST_PROJECT, graph);
    }

    @Test
    void parsesGroovyClass() {
        assertTrue(graph.hasNode("class:GroovyRoute"));
    }

    @Test
    void parsesGroovyDslRoute() {
        assertTrue(graph.hasNode("route:groovyTimer"));
    }

    @Test
    void groovyDslRoutesRecordTheirSourceFile() {
        String file = graph.getNode("route:groovyTimer").properties().get("file");
        assertNotNull(file, "discovery needs the source file to tell Groovy DSL routes from YAML routes");
        assertTrue(file.endsWith(".groovy"));
    }

    @Test
    void parsesFromEndpoint() {
        assertEquals("timer:groovyTick?period=5000",
                graph.getNode("route:groovyTimer").properties().get("fromUri"));
    }

    @Test
    void parsesToEndpoints() {
        List<GraphEdge> routesTo = graph.getOutgoingEdges("route:groovyTimer").stream()
                .filter(e -> e.type().equals(EdgeType.ROUTES_TO))
                .toList();
        assertEquals(1, routesTo.size());
        assertEquals("endpoint:direct:enrichOrder", routesTo.get(0).to());
    }

    @Test
    void detectsInlineGroovyScript() {
        List<GraphEdge> processors = graph.getOutgoingEdges("route:groovyTimer").stream()
                .filter(e -> e.type().equals(EdgeType.PROCESSES))
                .toList();
        boolean hasGroovyScript = processors.stream()
                .map(e -> graph.getNode(e.to()))
                .anyMatch(n -> "script-groovy".equals(n.properties().get("type")));
        assertTrue(hasGroovyScript);
    }

    @Test
    void parsesStandaloneGroovyScript() {
        assertTrue(graph.hasNode("resource:groovy/transform.groovy"));
        assertEquals(NodeType.RESOURCE_FILE,
                graph.getNode("resource:groovy/transform.groovy").type());
    }
}
