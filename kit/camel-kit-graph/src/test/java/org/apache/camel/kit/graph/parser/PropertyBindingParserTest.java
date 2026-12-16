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
package org.apache.camel.kit.graph.parser;

import java.util.Map;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PropertyBindingParserTest {

    static ProjectGraph graph;

    @BeforeAll
    static void setUp() {
        graph = new ProjectGraph();

        graph.addNode(new GraphNode(
                "config:camel.component.jms.connection-factory", NodeType.CONFIG_PROPERTY,
                Map.of("key", "camel.component.jms.connection-factory", "value", "#class:com.example.MyFactory")));
        graph.addNode(new GraphNode(
                "config:camel.component.xslt.saxon-extension-functions", NodeType.CONFIG_PROPERTY,
                Map.of("key", "camel.component.xslt.saxon-extension-functions", "value", "#bean:saxonFactory")));
        graph.addNode(new GraphNode(
                "config:camel.component.kafka.brokers", NodeType.CONFIG_PROPERTY,
                Map.of("key", "camel.component.kafka.brokers", "value", "localhost:9092")));
        graph.addNode(new GraphNode(
                "config:spring.datasource.url", NodeType.CONFIG_PROPERTY,
                Map.of("key", "spring.datasource.url", "value", "jdbc:postgresql://localhost/orders")));

        graph.addNode(new GraphNode(
                "class:com.example.MyFactory", NodeType.CLASS,
                Map.of("name", "MyFactory")));
        graph.addNode(new GraphNode(
                "class:com.example.SaxonFactory", NodeType.CLASS,
                Map.of("name", "SaxonFactory", "bean", "true", "beanName", "saxonFactory")));

        new PropertyBindingParser().parse(graph, "spring-boot");
    }

    @Test
    void createsInstantiatesEdgeForClassPrefix() {
        var edges = graph.getOutgoingEdges("config:camel.component.jms.connection-factory").stream()
                .filter(e -> e.type().equals(EdgeType.INSTANTIATES))
                .toList();
        assertEquals(1, edges.size());
        assertEquals("class:com.example.MyFactory", edges.get(0).to());
    }

    @Test
    void createsReferencesBeanEdgeForBeanPrefix() {
        var edges = graph.getOutgoingEdges("config:camel.component.xslt.saxon-extension-functions").stream()
                .filter(e -> e.type().equals(EdgeType.REFERENCES_BEAN))
                .toList();
        assertEquals(1, edges.size());
        assertEquals("class:com.example.SaxonFactory", edges.get(0).to());
    }

    @Test
    void skipsPlainValues() {
        var edges = graph.getOutgoingEdges("config:camel.component.kafka.brokers").stream()
                .filter(e -> e.type().equals(EdgeType.INSTANTIATES) || e.type().equals(EdgeType.REFERENCES_BEAN))
                .toList();
        assertTrue(edges.isEmpty(), "Plain string values should not create INSTANTIATES or REFERENCES_BEAN edges");
    }

    @Test
    void createsSyntheticDataSourceForSpringBoot() {
        assertNotNull(graph.getNode("synthetic:javax.sql.DataSource"),
                "Should create synthetic DataSource node for spring.datasource.* properties");
        var edges = graph.getOutgoingEdges("config:spring.datasource.url").stream()
                .filter(e -> e.type().equals(EdgeType.CONFIGURES))
                .toList();
        assertFalse(edges.isEmpty(), "spring.datasource.url should CONFIGURES the synthetic DataSource");
    }

    @Test
    void handlesHyphenatedBeanName() {
        ProjectGraph g = new ProjectGraph();
        g.addNode(new GraphNode(
                "config:test.prop", NodeType.CONFIG_PROPERTY,
                Map.of("key", "test.prop", "value", "#bean:my-connection-factory")));
        g.addNode(new GraphNode(
                "class:MyFactory", NodeType.CLASS,
                Map.of("name", "MyFactory", "bean", "true", "beanName", "my-connection-factory")));

        new PropertyBindingParser().parse(g, null);

        var edges = g.getOutgoingEdges("config:test.prop").stream()
                .filter(e -> e.type().equals(EdgeType.REFERENCES_BEAN))
                .toList();
        assertEquals(1, edges.size(), "Should match hyphenated bean name");
        assertEquals("class:MyFactory", edges.get(0).to());
    }

    @Test
    void createsReferencesBeanForAutowired() {
        ProjectGraph g = new ProjectGraph();
        g.addNode(new GraphNode(
                "config:test.auto", NodeType.CONFIG_PROPERTY,
                Map.of("key", "test.auto", "value", "#autowired")));

        new PropertyBindingParser().parse(g, null);

        var edges = g.getOutgoingEdges("config:test.auto").stream()
                .filter(e -> e.type().equals(EdgeType.REFERENCES_BEAN))
                .toList();
        assertEquals(1, edges.size());
        assertTrue(edges.get(0).to().contains("synthetic:autowired:"));
    }

    @Test
    void createsReferencesPropertyForPropertyPrefix() {
        ProjectGraph g = new ProjectGraph();
        g.addNode(new GraphNode(
                "config:test.ref", NodeType.CONFIG_PROPERTY,
                Map.of("key", "test.ref", "value", "#property:other.key")));
        g.addNode(new GraphNode(
                "config:other.key", NodeType.CONFIG_PROPERTY,
                Map.of("key", "other.key", "value", "someValue")));

        new PropertyBindingParser().parse(g, null);

        var edges = g.getOutgoingEdges("config:test.ref").stream()
                .filter(e -> e.type().equals(EdgeType.REFERENCES_PROPERTY))
                .toList();
        assertEquals(1, edges.size());
        assertEquals("config:other.key", edges.get(0).to());
    }

    @Test
    void createsReferencesBeanForTypePrefix() {
        ProjectGraph g = new ProjectGraph();
        g.addNode(new GraphNode(
                "config:test.typed", NodeType.CONFIG_PROPERTY,
                Map.of("key", "test.typed", "value", "#type:com.example.MyConverter")));

        new PropertyBindingParser().parse(g, null);

        var edges = g.getOutgoingEdges("config:test.typed").stream()
                .filter(e -> e.type().equals(EdgeType.REFERENCES_BEAN))
                .toList();
        assertEquals(1, edges.size());
        assertTrue(edges.get(0).to().contains("MyConverter"));
    }
}
