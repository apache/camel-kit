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

import org.apache.camel.kit.command.KitOptionParser;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.query.RouteFlowTracer;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;

@CommandDefinition(name = "route-flow", description = "Trace message path through a route")
public class GraphRouteFlowCommand extends GraphQueryCommand {
    @Argument(required = true, index = "0")
    String routeId;
    @Option(parser = KitOptionParser.class, name = "from-endpoint", defaultValue = "false",
            hasValue = false)
    boolean fromEndpoint;

    @Override
    protected String execute(ProjectGraph graph) {
        RouteFlowTracer tracer = new RouteFlowTracer(graph);
        List<RouteFlowTracer.FlowStep> steps = fromEndpoint ? tracer.traceFromEndpoint(routeId) : tracer.trace(routeId);
        ObjectNode root = GraphJsonWriter.createObject();
        root.put("found", !steps.isEmpty());
        ArrayNode arr = root.putArray("steps");
        steps.forEach(s -> {
            ObjectNode o = arr.addObject();
            o.put("nodeId", s.nodeId());
            o.put("type", s.type());
            o.put("label", s.label());
            o.put("depth", s.depth());
        });
        return GraphJsonWriter.toJson(root);
    }
}
