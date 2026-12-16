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

import java.util.TreeSet;

import org.apache.camel.kit.command.KitOptionParser;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.EdgeType;
import org.apache.camel.kit.graph.query.GraphQuery;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;

@CommandDefinition(name = "neighbors", description = "BFS traversal from a node")
public class GraphNeighborsCommand extends GraphQueryCommand {
    @Argument(required = true, index = "0", description = "Node ID")
    String nodeId;
    @Option(parser = KitOptionParser.class, name = "direction", defaultValue = "both")
    String direction;
    @Option(parser = KitOptionParser.class, name = "edge-type")
    String edgeType;
    @Option(parser = KitOptionParser.class, name = "depth", defaultValue = "1")
    int depth;

    @Override
    protected String execute(ProjectGraph graph) {
        GraphQuery query = new GraphQuery(graph);
        if (edgeType != null && !types.edgeNames().contains(edgeType)) {
            var names = new TreeSet<>(types.edgeNames());
            graph.getEdges().forEach(edge -> names.add(edge.type().name()));
            if (!names.contains(edgeType)) {
                return invalidType("edge", edgeType, names);
            }
        }
        EdgeType et = edgeType == null ? null : types.edgeType(edgeType);
        GraphQuery.NeighborResult result = query.neighbors(nodeId, direction, et, depth);
        ObjectNode root = GraphJsonWriter.createObject();
        root.put("found", !result.nodes().isEmpty());
        root.put("total", result.nodes().size());
        root.set("nodes", GraphJsonWriter.nodesToArray(result.nodes()));
        root.set("edges", GraphJsonWriter.edgesToArray(result.edges()));
        return GraphJsonWriter.toJson(root);
    }
}
