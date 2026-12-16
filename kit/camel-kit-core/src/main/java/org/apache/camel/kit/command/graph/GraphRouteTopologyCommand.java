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
import java.util.Map;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.query.RouteTopology;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "route-topology", description = "Show route connectivity map")
public class GraphRouteTopologyCommand extends GraphQueryCommand {

    @Override
    protected String execute(ProjectGraph graph) {
        RouteTopology topology = new RouteTopology(graph);
        Map<String, List<RouteTopology.RouteConnection>> routeMap = topology.build();

        ObjectNode root = GraphJsonWriter.createObject();
        ObjectNode routes = root.putObject("routes");

        routeMap.forEach((routeId, connections) -> {
            ArrayNode conns = routes.putArray(routeId);
            connections.forEach(conn -> {
                ObjectNode c = conns.addObject();
                c.put("target", conn.targetRouteId());
                c.put("scheme", conn.scheme());
                c.put("uri", conn.endpointUri());
            });
        });

        return GraphJsonWriter.toJson(root);
    }
}
