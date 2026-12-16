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

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.adapter.biztalk.BizTalkGraphAdapter;
import org.apache.camel.kit.graph.model.GraphNode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BizTalkBindingParserTest {

    private static final Path TEST_DATA_DIR = Paths.get("src/test/resources/testdata/biztalk");
    private static final Path TEST_BINDING = TEST_DATA_DIR.resolve("PortBindings.xml");

    @Test
    void testParseAdapterNodes() {
        ProjectGraph graph = new ProjectGraph();
        BizTalkBindingParser parser = new BizTalkBindingParser();

        parser.parse(TEST_BINDING, graph);

        List<GraphNode> adapters = graph.findByType(BizTalkGraphAdapter.ADAPTER);
        assertEquals(2, adapters.size(), "Should parse exactly 2 adapter nodes (FILE and SQL)");
    }

    @Test
    void testParseReceiveLocation() {
        ProjectGraph graph = new ProjectGraph();
        BizTalkBindingParser parser = new BizTalkBindingParser();

        parser.parse(TEST_BINDING, graph);

        List<GraphNode> adapters = graph.findByType(BizTalkGraphAdapter.ADAPTER);
        Map<String, GraphNode> adapterMap = adapters.stream()
                .collect(java.util.stream.Collectors.toMap(
                        n -> n.properties().get("name"),
                        n -> n));

        GraphNode receiveLocation = adapterMap.get("ReceiveLocation_FileOrders");
        assertNotNull(receiveLocation, "ReceiveLocation_FileOrders should exist");
        assertEquals("biztalk-adapter:ReceiveLocation_FileOrders", receiveLocation.id());
        assertEquals("ReceiveLocation_FileOrders", receiveLocation.properties().get("name"));
        assertEquals("receive", receiveLocation.properties().get("direction"));
        assertEquals("FILE", receiveLocation.properties().get("transportType"));
        assertEquals("C:\\Orders\\In\\*.xml", receiveLocation.properties().get("address"));
        assertEquals("MyApp.Pipelines.XMLReceive", receiveLocation.properties().get("pipelineName"));
        assertEquals("60", receiveLocation.properties().get("pollingInterval"));
    }

    @Test
    void testParseSendPort() {
        ProjectGraph graph = new ProjectGraph();
        BizTalkBindingParser parser = new BizTalkBindingParser();

        parser.parse(TEST_BINDING, graph);

        List<GraphNode> adapters = graph.findByType(BizTalkGraphAdapter.ADAPTER);
        Map<String, GraphNode> adapterMap = adapters.stream()
                .collect(java.util.stream.Collectors.toMap(
                        n -> n.properties().get("name"),
                        n -> n));

        GraphNode sendPort = adapterMap.get("SendPort_Invoices");
        assertNotNull(sendPort, "SendPort_Invoices should exist");
        assertEquals("biztalk-adapter:SendPort_Invoices", sendPort.id());
        assertEquals("SendPort_Invoices", sendPort.properties().get("name"));
        assertEquals("send", sendPort.properties().get("direction"));
        assertEquals("SQL", sendPort.properties().get("transportType"));
        assertEquals("mssql://localhost/InvoiceDB", sendPort.properties().get("address"));
        assertEquals("Microsoft.BizTalk.DefaultPipelines.PassThruTransmit", sendPort.properties().get("pipelineName"));
    }

    @Test
    void testSilentlyHandlesInvalidFile() {
        ProjectGraph graph = new ProjectGraph();
        BizTalkBindingParser parser = new BizTalkBindingParser();

        Path nonExistent = Paths.get("does-not-exist.xml");
        assertDoesNotThrow(() -> parser.parse(nonExistent, graph));
        assertEquals(0, graph.nodeCount(), "Should not add any nodes for non-existent file");
    }

    @Test
    void testSilentlyHandlesMalformedXml() {
        ProjectGraph graph = new ProjectGraph();
        BizTalkBindingParser parser = new BizTalkBindingParser();

        Path malformed = Paths.get("src/test/resources/testdata/biztalk/malformed.odx");
        assertDoesNotThrow(() -> parser.parse(malformed, graph));
    }
}
