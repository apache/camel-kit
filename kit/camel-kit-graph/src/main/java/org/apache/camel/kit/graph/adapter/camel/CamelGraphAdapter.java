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
package org.apache.camel.kit.graph.adapter.camel;

import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.model.*;

/**
 * Graph adapter for Apache Camel routes and components. Used by the Camel upgrade pack for 2.x→4.x and 3.x→4.x
 * migrations and Fuse migrations.
 *
 * Camel types (CAMEL_ROUTE, CAMEL_ENDPOINT, CAMEL_PROCESSOR) are already owned by core, so this adapter declares no
 * provider-namespaced types and reads the core types when summarizing.
 */
public final class CamelGraphAdapter implements GraphTypeAdapter {

    @Override
    public Map<String, NodeType> nodeTypes() {
        return Map.of();
    }

    @Override
    public Map<String, EdgeType> edgeTypes() {
        return Map.of();
    }

    @Override
    public int summaryOrder() {
        return 0; // Default order
    }

    @Override
    public Optional<String> summarize(ProjectGraph graph) {
        int routes = graph.findByType(NodeType.CAMEL_ROUTE).size();
        if (routes > 0) {
            String camelVersion = RuntimeDetector.findArtifactVersion(graph, "org.apache.camel", "camel-core");
            if (camelVersion == null) {
                camelVersion = RuntimeDetector.findMavenProperty(graph, "camel.version");
            }
            return Optional.of("Apache Camel" + (camelVersion != null ? " " + camelVersion : "")
                               + " (" + routes + " routes)");
        }
        return Optional.empty();
    }
}
