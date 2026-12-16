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

class GraphProjectNormsCommandTest {
    static final ObjectMapper MAPPER = new ObjectMapper();
    @TempDir
    Path tempDir;
    Path graphFile;

    @BeforeEach
    void setUp() throws Exception {
        graphFile = TestGraphs.writeToTempFile(TestGraphs.sampleProject(), tempDir);
    }

    @Test
    void returnsNaming() throws Exception {
        JsonNode r = MAPPER.readTree(run());
        assertTrue(r.has("naming"));
        assertTrue(r.get("naming").has("detectedPattern"));
        assertTrue(r.get("naming").get("routeIds").size() > 0);
    }

    @Test
    void returnsErrorHandling() throws Exception {
        JsonNode r = MAPPER.readTree(run());
        assertTrue(r.has("errorHandling"));
        assertTrue(r.get("errorHandling").has("coverage"));
    }

    @Test
    void returnsProperties() throws Exception {
        JsonNode r = MAPPER.readTree(run());
        assertTrue(r.has("properties"));
        assertTrue(r.get("properties").has("count"));
    }

    @Test
    void returnsStepCounts() throws Exception {
        JsonNode r = MAPPER.readTree(run());
        assertTrue(r.has("stepCounts"));
        assertTrue(r.get("stepCounts").has("p75"));
    }

    private String run() {
        StringWriter out = new StringWriter(), err = new StringWriter();
        CommandRunner cl = new CommandRunner(new GraphProjectNormsCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        assertEquals(0, cl.execute("--graph-file", graphFile.toString()), "Failed: " + err);
        return out.toString().trim();
    }
}
