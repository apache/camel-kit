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

import java.util.*;

import org.apache.camel.kit.command.KitOptionParser;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.query.GraphQuery;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;

@CommandDefinition(name = "impact", description = "Transitive closure — upstream/downstream of a node")
public class GraphImpactCommand extends GraphQueryCommand {
    @Argument(required = true, index = "0")
    String nodeId;
    @Option(parser = KitOptionParser.class, name = "direction", defaultValue = "both")
    String direction;

    @Override
    protected String execute(ProjectGraph graph) {
        GraphQuery query = new GraphQuery(graph);
        List<GraphNode> impacted;
        if ("both".equals(direction)) {
            List<GraphNode> up = query.impact(nodeId, "upstream");
            List<GraphNode> down = query.impact(nodeId, "downstream");
            impacted = new ArrayList<>(up);
            down.stream().filter(n -> up.stream().noneMatch(u -> u.id().equals(n.id()))).forEach(impacted::add);
        } else {
            impacted = query.impact(nodeId, direction);
        }
        Map<String, List<GraphNode>> byType = new LinkedHashMap<>();
        impacted.forEach(n -> byType.computeIfAbsent(n.type().name(), k -> new ArrayList<>()).add(n));
        ObjectNode root = GraphJsonWriter.createObject();
        root.put("found", !impacted.isEmpty());
        root.put("total", impacted.size());
        ObjectNode bt = root.putObject("byType");
        byType.forEach((type, nodes) -> bt.set(type, GraphJsonWriter.nodesToArray(nodes)));
        return GraphJsonWriter.toJson(root);
    }
}
