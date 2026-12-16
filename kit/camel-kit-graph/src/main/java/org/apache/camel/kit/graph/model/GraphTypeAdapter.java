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
package org.apache.camel.kit.graph.model;

import java.util.Map;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;

/** A catalog-selected schema and its domain analysis. The provider ID owns its type namespace. */
public interface GraphTypeAdapter {
    /** Map wire names to their canonical types. A type without a legacy alias maps its own name. */
    Map<String, NodeType> nodeTypes();

    Map<String, EdgeType> edgeTypes();

    /** Init lists matching summaries in ascending order. Equal values retain registration order. */
    default int summaryOrder() {
        return 0;
    }

    /** Describe the migration evidence in the graph. Empty means the adapter found no matching project. */
    Optional<String> summarize(ProjectGraph graph);
}
