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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.kit.command.CliCommand;
import org.apache.camel.kit.command.KitOptionParser;
import org.apache.camel.kit.command.PathConverter;
import org.apache.camel.kit.graph.GraphSerializer;
import org.apache.camel.kit.graph.GraphVisualizer;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.workflow.MigrationParsers;

import org.aesh.command.CommandDefinition;
import org.aesh.command.completer.CompleterInvocation;
import org.aesh.command.completer.OptionCompleter;
import org.aesh.command.option.Option;

@CommandDefinition(name = "visualize", description = "Generate interactive HTML graph visualization")
public class GraphVisualizeCommand extends CliCommand {
    @Option(parser = KitOptionParser.class, name = "input", shortName = 'i',
            defaultValue = ".camel-kit/project-graph.json",
            converter = PathConverter.class)
    Path input;
    @Option(parser = KitOptionParser.class, name = "output", shortName = 'o',
            defaultValue = ".camel-kit/project-graph.html",
            converter = PathConverter.class)
    Path output;
    @Option(parser = KitOptionParser.class, name = "library", shortName = 'l',
            description = "Visualization library: cytoscape, d3, vis-network, antv-g6",
            defaultValue = "cytoscape", completer = LibCandidates.class)
    String library;

    public static class LibCandidates
            implements OptionCompleter<CompleterInvocation> {
        public void complete(CompleterInvocation invocation) {
            invocation.addAllCompleterValues(List.of("cytoscape", "d3", "vis-network", "antv-g6"));
        }
    }

    @Override
    public Integer call() {
        PrintWriter err = this.err;
        if (!Files.exists(input)) {
            err.println("Graph not found: " + input + ". Run 'graph generate' first.");
            err.flush();
            return 1;
        }
        try {
            ProjectGraph graph = GraphSerializer.read(input, MigrationParsers.catalogForAvailablePacks().graphTypes());
            err.println("Reading: " + input + " (" + graph.nodeCount() + " nodes, " + graph.edgeCount() + " edges)");
            String html = GraphVisualizer.generate(graph, library);
            Files.createDirectories(output.getParent());
            Files.writeString(output, html);
            err.println("Written to: " + output + " (library: " + library + ")");
            err.flush();
            return 0;
        } catch (Exception e) {
            err.println("Error: " + e.getMessage());
            err.flush();
            return 1;
        }
    }
}
