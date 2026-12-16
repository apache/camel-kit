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

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.query.DeadCodeAnalyzer;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "dead-code", description = "Report graph-covered structural retirement candidates")
public class GraphDeadCodeCommand extends GraphQueryCommand {

    @Override
    protected String execute(ProjectGraph graph) {
        DeadCodeAnalyzer analyzer = new DeadCodeAnalyzer(graph);
        DeadCodeAnalyzer.DeadCodeResult result = analyzer.analyze();

        ObjectNode root = GraphJsonWriter.createObject();
        root.put("available", true);
        root.set("unusedArtifacts", GraphJsonWriter.nodesToArray(result.unusedArtifacts()));
        root.set("orphanedRoutes", GraphJsonWriter.nodesToArray(result.orphanedRoutes()));
        root.set("unusedProperties", GraphJsonWriter.nodesToArray(result.unusedProperties()));

        ObjectNode summary = root.putObject("summary");
        summary.put("unusedArtifacts", result.unusedArtifacts().size());
        summary.put("orphanedRoutes", result.orphanedRoutes().size());
        summary.put("unusedProperties", result.unusedProperties().size());

        return GraphJsonWriter.toJson(root);
    }
}
