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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.Map;

import org.apache.camel.kit.CommandRunner;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.EdgeType;
import org.apache.camel.kit.graph.model.GraphEdge;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class GraphRouteContextCommandTest {
    static final ObjectMapper MAPPER = new ObjectMapper();
    @TempDir
    Path tempDir;
    Path graphFile;

    @BeforeEach
    void setUp() throws Exception {
        graphFile = TestGraphs.writeToTempFile(TestGraphs.sampleProject(), tempDir);
    }

    @Test
    void returnsRouteId() throws Exception {
        assertEquals("route:order-process", MAPPER.readTree(run("route:order-process")).get("route").asText());
    }

    @Test
    void returnsUpstream() throws Exception {
        assertTrue(MAPPER.readTree(run("route:order-process")).has("upstream"));
    }

    @Test
    void returnsDownstream() throws Exception {
        assertTrue(MAPPER.readTree(run("route:order-process")).has("downstream"));
    }

    @Test
    void returnsEndpointClassification() throws Exception {
        JsonNode ep = MAPPER.readTree(run("route:order-process")).get("endpoints");
        assertTrue(ep.has("internal"));
        assertTrue(ep.has("externalInfra"));
        assertTrue(ep.has("externalApi"));
    }

    @Test
    void classifiesKafkaAsInfra() throws Exception {
        JsonNode infra = MAPPER.readTree(run("route:order-process")).get("endpoints").get("externalInfra");
        boolean found = false;
        for (JsonNode n : infra)
            if (n.asText().contains("kafka"))
                found = true;
        assertTrue(found);
    }

    @Test
    void returnsErrorFlow() throws Exception {
        assertTrue(MAPPER.readTree(run("route:order-process")).has("errorFlow"));
    }

    @Test
    void doesNotThrowWhenProcessorLabelIsNull() throws Exception {
        ProjectGraph graph = TestGraphs.sampleProject();
        graph.addNode(new GraphNode(
                "proc:no-type", NodeType.CAMEL_PROCESSOR, Map.of("name", "anonymous")));
        graph.addEdge(new GraphEdge(
                "route:order-process", "proc:no-type", EdgeType.PROCESSES, Map.of("order", "0")));
        Path subDir = tempDir.resolve("null-label");
        java.nio.file.Files.createDirectories(subDir);
        Path gf = TestGraphs.writeToTempFile(graph, subDir);
        String json = runWithGraph(gf, "route:order-process");
        assertTrue(MAPPER.readTree(json).has("errorFlow"));
    }

    private String run(String routeId) {
        return runWithGraph(graphFile, routeId);
    }

    private String runWithGraph(Path gf, String routeId) {
        StringWriter out = new StringWriter(), err = new StringWriter();
        CommandRunner cl = new CommandRunner(new GraphRouteContextCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        assertEquals(0, cl.execute("--graph-file", gf.toString(), routeId));
        return out.toString().trim();
    }
}
