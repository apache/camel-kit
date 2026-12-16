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

import org.apache.camel.kit.CommandRunner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class GraphParameterlessCommandsTest {
    static final ObjectMapper MAPPER = new ObjectMapper();
    @TempDir
    Path tempDir;
    Path graphFile;

    @BeforeEach
    void setUp() throws Exception {
        graphFile = TestGraphs.writeToTempFile(TestGraphs.sampleProject(), tempDir);
    }

    @Test
    void statsReturnsNodeAndEdgeCounts() throws Exception {
        JsonNode r = MAPPER.readTree(run(new GraphStatsCommand()));
        assertTrue(r.get("available").asBoolean());
        assertTrue(r.get("nodes").asInt() > 0);
        assertTrue(r.get("nodesByType").has("CAMEL_ROUTE"));
    }

    @Test
    void routeTopologyReturnsRoutes() throws Exception {
        JsonNode r = MAPPER.readTree(run(new GraphRouteTopologyCommand()));
        assertTrue(r.has("routes"));
        assertTrue(r.get("routes").size() > 0);
    }

    @Test
    void deadCodeDetectsUnusedArtifact() throws Exception {
        JsonNode r = MAPPER.readTree(run(new GraphDeadCodeCommand()));
        assertTrue(r.get("available").asBoolean());
        assertTrue(r.has("unusedArtifacts"));
        assertTrue(r.has("orphanedRoutes"));
        assertTrue(r.has("unusedProperties"));
        boolean found = false;
        for (JsonNode n : r.get("unusedArtifacts")) {
            if (n.get("id").asText().contains("camel-jdbc"))
                found = true;
        }
        assertTrue(found, "camel-jdbc should be unused");
    }

    @Test
    void deadCodeHelpQualifiesGraphFindingsAsCandidates() {
        String description = new CommandRunner(new GraphDeadCodeCommand())
                .parser().getProcessedCommand().description();
        assertEquals("Report graph-covered structural retirement candidates", description);
    }

    private String run(GraphQueryCommand cmd) {
        StringWriter out = new StringWriter(), err = new StringWriter();
        CommandRunner cl = new CommandRunner(cmd);
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        assertEquals(0, cl.execute("--graph-file", graphFile.toString()), "Failed: " + err);
        return out.toString().trim();
    }
}
