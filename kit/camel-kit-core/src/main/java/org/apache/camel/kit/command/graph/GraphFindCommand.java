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

import java.util.List;
import java.util.TreeSet;

import org.apache.camel.kit.command.KitOptionParser;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;
import org.apache.camel.kit.graph.query.GraphQuery;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;

@CommandDefinition(name = "find", description = "Find nodes by type and name pattern")
public class GraphFindCommand extends GraphQueryCommand {
    @Option(parser = KitOptionParser.class, name = "type",
            description = "Node type filter")
    String type;
    @Option(parser = KitOptionParser.class, name = "name",
            description = "Name pattern (regex)", defaultValue = ".*")
    String namePattern;

    @Override
    protected String execute(ProjectGraph graph) {
        if (type != null && !types.nodeNames().contains(type)) {
            var names = new TreeSet<>(types.nodeNames());
            graph.getNodes().values().forEach(node -> names.add(node.type().name()));
            if (!names.contains(type)) {
                return invalidType("node", type, names);
            }
        }
        NodeType nodeType = type == null ? null : types.nodeType(type);
        GraphQuery query = new GraphQuery(graph);
        List<GraphNode> nodes = query.find(namePattern, nodeType);
        ObjectNode root = GraphJsonWriter.createObject();
        root.put("found", !nodes.isEmpty());
        root.put("total", nodes.size());
        root.set("nodes", GraphJsonWriter.nodesToArray(nodes));
        return GraphJsonWriter.toJson(root);
    }
}
