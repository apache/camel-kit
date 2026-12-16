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
import java.util.stream.Collectors;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;
import org.apache.camel.kit.graph.query.GraphQuery;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "project-context", description = "Extract project conventions for implementation (composite)")
public class GraphProjectContextCommand extends GraphQueryCommand {

    @Override
    protected String execute(ProjectGraph graph) {
        GraphQuery query = new GraphQuery(graph);
        ObjectNode root = GraphJsonWriter.createObject();

        // Property conventions
        List<GraphNode> properties = query.find(".*", NodeType.CONFIG_PROPERTY);
        List<String> keys = properties.stream()
                .map(p -> p.properties().getOrDefault("key", p.id()))
                .collect(Collectors.toList());
        long dotCount = keys.stream().filter(k -> k.contains(".")).count();
        long underCount = keys.stream().filter(k -> k.contains("_")).count();

        ObjectNode pc = root.putObject("propertyConventions");
        ArrayNode propsArr = pc.putArray("properties");
        properties.forEach(p -> {
            ObjectNode o = propsArr.addObject();
            o.put("key", p.properties().getOrDefault("key", p.id()));
            String v = p.properties().getOrDefault("value", "");
            if (!v.isEmpty())
                o.put("value", v);
        });
        pc.put("namingStyle", underCount > dotCount ? "underscore-separated" : "dot-separated-lowercase");

        // Existing beans
        List<GraphNode> classes = query.find(".*", NodeType.CLASS);
        ArrayNode beans = root.putArray("existingBeans");
        classes.forEach(c -> {
            ObjectNode b = beans.addObject();
            b.put("name", c.properties().getOrDefault("name", c.id()));
            b.put("fqn", c.properties().getOrDefault("fqn", ""));
            b.put("id", c.id());
        });

        // Dependency versions
        List<GraphNode> artifacts = query.find(".*", NodeType.MAVEN_ARTIFACT);
        ObjectNode versions = root.putObject("dependencyVersions");
        artifacts.forEach(a -> versions.put(
                a.properties().getOrDefault("artifactId", a.id()),
                a.properties().getOrDefault("version", "unknown")));

        // Route directory
        List<GraphNode> resources = query.find(".*\\.camel\\.yaml", NodeType.RESOURCE_FILE);
        if (resources.isEmpty())
            resources = query.find(".*\\.xml", NodeType.RESOURCE_FILE);
        String dir = "src/main/resources/camel";
        if (!resources.isEmpty()) {
            String path = resources.get(0).properties().getOrDefault("path", "");
            int ls = path.lastIndexOf('/');
            if (ls > 0)
                dir = path.substring(0, ls);
        }
        root.put("routeDirectory", dir);

        return GraphJsonWriter.toJson(root);
    }
}
