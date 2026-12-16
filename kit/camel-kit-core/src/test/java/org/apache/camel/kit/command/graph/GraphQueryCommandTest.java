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
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.CommandRunner;

import org.aesh.command.CommandDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class GraphQueryCommandTest {

    @TempDir
    Path tempDir;

    @CommandDefinition(name = "test-query", description = "Test query")
    static class TestQueryCommand extends GraphQueryCommand {
        @Override
        protected String execute(org.apache.camel.kit.graph.ProjectGraph graph) {
            return "{\"ok\":true,\"nodes\":" + graph.nodeCount() + "}";
        }
    }

    @Test
    void missingGraphFileReturnsExitCode1() {
        StringWriter out = new StringWriter(), err = new StringWriter();
        CommandRunner cmd = new CommandRunner(new TestQueryCommand());
        cmd.setOut(new PrintWriter(out));
        cmd.setErr(new PrintWriter(err));
        assertEquals(1, cmd.execute("--graph-file", tempDir.resolve("none.json").toString()));
        assertTrue(err.toString().contains("Graph not found"));
    }

    @Test
    void invalidJsonReturnsExitCode1() throws Exception {
        Path bad = tempDir.resolve("bad.json");
        Files.writeString(bad, "not json");
        StringWriter out = new StringWriter(), err = new StringWriter();
        CommandRunner cmd = new CommandRunner(new TestQueryCommand());
        cmd.setOut(new PrintWriter(out));
        cmd.setErr(new PrintWriter(err));
        assertEquals(1, cmd.execute("--graph-file", bad.toString()));
        assertTrue(err.toString().contains("Invalid graph file"));
    }

    @Test
    void validGraphReturnsExitCode0() throws Exception {
        Path gf = TestGraphs.writeToTempFile(TestGraphs.sampleProject(), tempDir);
        StringWriter out = new StringWriter(), err = new StringWriter();
        CommandRunner cmd = new CommandRunner(new TestQueryCommand());
        cmd.setOut(new PrintWriter(out));
        cmd.setErr(new PrintWriter(err));
        assertEquals(0, cmd.execute("--graph-file", gf.toString()));
        assertTrue(out.toString().contains("\"ok\":true"));
    }
}
