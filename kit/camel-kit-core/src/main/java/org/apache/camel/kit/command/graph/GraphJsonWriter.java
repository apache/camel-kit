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

import org.apache.camel.kit.graph.model.GraphEdge;
import org.apache.camel.kit.graph.model.GraphNode;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class GraphJsonWriter {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private GraphJsonWriter() {
    }

    public static ObjectNode createObject() {
        return MAPPER.createObjectNode();
    }

    public static ArrayNode createArray() {
        return MAPPER.createArrayNode();
    }

    public static ObjectNode nodeToJson(GraphNode node) {
        ObjectNode json = MAPPER.createObjectNode();
        json.put("id", node.id());
        json.put("type", node.type().name());
        ObjectNode props = json.putObject("properties");
        node.properties().forEach(props::put);
        return json;
    }

    public static ObjectNode edgeToJson(GraphEdge edge) {
        ObjectNode json = MAPPER.createObjectNode();
        json.put("from", edge.from());
        json.put("to", edge.to());
        json.put("type", edge.type().name());
        if (edge.properties() != null && !edge.properties().isEmpty()) {
            ObjectNode props = json.putObject("properties");
            edge.properties().forEach(props::put);
        }
        return json;
    }

    public static ArrayNode nodesToArray(List<GraphNode> nodes) {
        ArrayNode array = MAPPER.createArrayNode();
        nodes.forEach(n -> array.add(nodeToJson(n)));
        return array;
    }

    public static ArrayNode edgesToArray(List<GraphEdge> edges) {
        ArrayNode array = MAPPER.createArrayNode();
        edges.forEach(e -> array.add(edgeToJson(e)));
        return array;
    }

    public static String toJson(ObjectNode root) {
        try {
            return MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            return "{\"error\":\"JSON serialization failed\"}";
        }
    }
}
