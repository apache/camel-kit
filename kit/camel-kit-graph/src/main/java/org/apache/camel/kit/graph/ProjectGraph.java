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
package org.apache.camel.kit.graph;

import java.util.*;
import java.util.stream.Collectors;

import org.apache.camel.kit.graph.model.*;

public class ProjectGraph {

    private final Map<String, GraphNode> nodes = new LinkedHashMap<>();
    private final List<GraphEdge> edges = new ArrayList<>();

    public synchronized void addNode(GraphNode node) {
        nodes.put(node.id(), node);
    }

    public synchronized boolean hasNode(String id) {
        return nodes.containsKey(id);
    }

    public synchronized GraphNode getNode(String id) {
        return nodes.get(id);
    }

    public synchronized Map<String, GraphNode> getNodes() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
    }

    public synchronized List<GraphEdge> getEdges() {
        return List.copyOf(edges);
    }

    public synchronized Set<GraphEdge> getEdgeSet() {
        return Collections.unmodifiableSet(new HashSet<>(edges));
    }

    public synchronized void addEdge(GraphEdge edge) {
        edges.add(edge);
    }

    public synchronized List<GraphNode> findByType(NodeType type) {
        return nodes.values().stream()
                .filter(n -> n.type().equals(type))
                .collect(Collectors.toList());
    }

    public synchronized List<GraphEdge> getOutgoingEdges(String nodeId) {
        return edges.stream()
                .filter(e -> e.from().equals(nodeId))
                .collect(Collectors.toList());
    }

    public synchronized List<GraphEdge> getIncomingEdges(String nodeId) {
        return edges.stream()
                .filter(e -> e.to().equals(nodeId))
                .collect(Collectors.toList());
    }

    public synchronized int nodeCount() {
        return nodes.size();
    }

    public synchronized int edgeCount() {
        return edges.size();
    }

    public void merge(ProjectGraph other) {
        other.getNodes().values().forEach(this::addNode);
        other.getEdges().forEach(this::addEdge);
    }
}
