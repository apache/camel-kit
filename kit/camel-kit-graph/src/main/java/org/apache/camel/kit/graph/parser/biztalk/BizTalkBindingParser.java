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
package org.apache.camel.kit.graph.parser.biztalk;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.adapter.biztalk.BizTalkGraphAdapter;
import org.apache.camel.kit.graph.model.GraphNode;

/**
 * Parser for BizTalk binding XML files.
 * <p>
 * Binding files contain port and adapter configurations, including receive locations and send ports with their
 * transport types, addresses, pipelines, and polling intervals.
 * </p>
 */
public class BizTalkBindingParser {

    private static final String BIZTALK_NS = "http://schemas.microsoft.com/BizTalk/2003";
    private final Consumer<String> warningConsumer;

    public BizTalkBindingParser() {
        this(warning -> {
        });
    }

    public BizTalkBindingParser(Consumer<String> warningConsumer) {
        this.warningConsumer = Objects.requireNonNull(warningConsumer, "warningConsumer");
    }

    /**
     * Parse a single binding XML file and add adapter nodes to the graph.
     *
     * @param bindingFile the binding XML file to parse
     * @param graph       the project graph to populate
     */
    public void parse(Path bindingFile, ProjectGraph graph) {
        parse(bindingFile.getParent(), bindingFile, graph);
    }

    /** Parse a binding file while recording its path relative to the application root. */
    public void parse(Path projectRoot, Path bindingFile, ProjectGraph graph) {
        try {
            if (!Files.exists(bindingFile)) {
                return;
            }

            String relativeFile = projectRoot == null
                    ? bindingFile.getFileName().toString()
                    : projectRoot.relativize(bindingFile).toString().replace('\\', '/');
            parseBindingXml(bindingFile, relativeFile, graph);
        } catch (Exception e) {
            warningConsumer.accept("Failed to parse BizTalk binding file: " + bindingFile + " - " + e.getMessage());
        }
    }

    /**
     * Parse the binding XML file using StAX.
     */
    private void parseBindingXml(Path bindingFile, String relativeFile, ProjectGraph graph) throws Exception {
        List<GraphNode> pendingNodes = new ArrayList<>();
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);

        try (InputStream input = new ByteArrayInputStream(
                org.apache.camel.kit.graph.parser.GraphParser.readSource(bindingFile))) {
            XMLStreamReader reader = factory.createXMLStreamReader(input);

            try {
                while (reader.hasNext()) {
                    int event = reader.next();

                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String localName = reader.getLocalName();

                        if ("ReceiveLocation".equals(localName)) {
                            parseReceiveLocation(reader, relativeFile, pendingNodes);
                        } else if ("SendPort".equals(localName)) {
                            parseSendPort(reader, relativeFile, pendingNodes);
                        }
                    }
                }

                // Commit all nodes only after successful parse
                pendingNodes.forEach(graph::addNode);
            } finally {
                reader.close();
            }
        }
    }

    /**
     * Parse ReceiveLocation element and create adapter node.
     */
    private void parseReceiveLocation(
            XMLStreamReader reader, String relativeFile, List<GraphNode> pendingNodes)
            throws Exception {
        String name = reader.getAttributeValue(null, "Name");
        String address = null;
        String transportType = null;
        String pipelineName = null;
        String pollingInterval = null;
        int depth = 1;

        while (reader.hasNext() && depth > 0) {
            int event = reader.next();

            if (event == XMLStreamConstants.START_ELEMENT) {
                String localName = reader.getLocalName();

                if ("Address".equals(localName)) {
                    address = reader.getElementText();
                    // getElementText() consumes the end tag, so don't increment depth
                    continue;
                } else if ("TransportType".equals(localName)) {
                    transportType = reader.getAttributeValue(null, "Name");
                    depth++;
                } else if ("ReceivePipeline".equals(localName)) {
                    pipelineName = reader.getAttributeValue(null, "Name");
                    depth++;
                } else if ("PollingInterval".equals(localName)) {
                    pollingInterval = reader.getElementText();
                    // getElementText() consumes the end tag, so don't increment depth
                    continue;
                } else {
                    depth++;
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }

        if (name != null) {
            String adapterId = "biztalk-adapter:" + name;

            Map<String, String> nodeProps = new HashMap<>();
            nodeProps.put("name", name);
            nodeProps.put("file", relativeFile);
            nodeProps.put("direction", "receive");
            if (transportType != null) {
                nodeProps.put("transportType", transportType);
            }
            if (address != null) {
                nodeProps.put("address", address);
            }
            if (pipelineName != null) {
                nodeProps.put("pipelineName", pipelineName);
            }
            if (pollingInterval != null) {
                nodeProps.put("pollingInterval", pollingInterval);
            }

            GraphNode adapterNode = new GraphNode(adapterId, BizTalkGraphAdapter.ADAPTER, nodeProps);
            pendingNodes.add(adapterNode);
        }
    }

    /**
     * Parse SendPort element and create adapter node.
     */
    private void parseSendPort(XMLStreamReader reader, String relativeFile, List<GraphNode> pendingNodes)
            throws Exception {
        String name = reader.getAttributeValue(null, "Name");
        String address = null;
        String transportType = null;
        String pipelineName = null;
        int depth = 1;

        while (reader.hasNext() && depth > 0) {
            int event = reader.next();

            if (event == XMLStreamConstants.START_ELEMENT) {
                String localName = reader.getLocalName();

                if ("Address".equals(localName)) {
                    address = reader.getElementText();
                    // getElementText() consumes the end tag, so don't increment depth
                    continue;
                } else if ("TransportType".equals(localName)) {
                    transportType = reader.getAttributeValue(null, "Name");
                    depth++;
                } else if ("SendPipeline".equals(localName)) {
                    pipelineName = reader.getAttributeValue(null, "Name");
                    depth++;
                } else {
                    depth++;
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }

        if (name != null) {
            String adapterId = "biztalk-adapter:" + name;

            Map<String, String> nodeProps = new HashMap<>();
            nodeProps.put("name", name);
            nodeProps.put("file", relativeFile);
            nodeProps.put("direction", "send");
            if (transportType != null) {
                nodeProps.put("transportType", transportType);
            }
            if (address != null) {
                nodeProps.put("address", address);
            }
            if (pipelineName != null) {
                nodeProps.put("pipelineName", pipelineName);
            }

            GraphNode adapterNode = new GraphNode(adapterId, BizTalkGraphAdapter.ADAPTER, nodeProps);
            pendingNodes.add(adapterNode);
        }
    }
}
