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
package org.apache.camel.kit.packs;

import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;

/**
 * Base interface for migration packs. Each migration family (Mule, BizTalk, Camel upgrade, Fuse) is responsible for: -
 * Source detection - Parser integrations - Graph adapters - Version-specific rules - Migration guides
 *
 * This architecture implements Issue #200: "Convert Mule, BizTalk, Camel upgrade and Fuse migrations into bundled
 * packs"
 */
public interface MigrationPack {

    /**
     * @return Unique identifier for this pack (e.g., "mule", "biztalk", "camel-upgrade", "fuse")
     */
    String packId();

    /**
     * @return Human-readable name (e.g., "MuleSoft Migration", "BizTalk Migration")
     */
    String displayName();

    /**
     * @return Version-specific variants this pack supports (e.g., ["3.x", "4.x"] for Mule)
     */
    List<String> supportedVersions();

    /**
     * Detect if this pack applies to the given project.
     *
     * @param  graph Project graph to analyze
     * @return       Detection confidence (0.0 = no evidence, 1.0 = definitive match)
     */
    double detectSource(ProjectGraph graph);

    /**
     * Get the graph adapter for this migration pack.
     *
     * @return Graph type adapter for this pack's node/edge types
     */
    GraphTypeAdapter getGraphAdapter();

    /**
     * Get migration guides for this pack.
     *
     * Per review feedback: Parsers are registered through pack.yaml descriptors, not returned by getParsers(). See
     * META-INF/camel-kit/packs/{pack-id}/pack.yaml
     *
     * @return List of guide resource paths
     */
    List<String> getMigrationGuides();

    /**
     * Whether this pack is enabled by default.
     *
     * @return true if should be active without explicit user selection
     */
    default boolean enabledByDefault() {
        return false;
    }

    /**
     * Get version-specific detection rules.
     *
     * @param  graph Project graph
     * @return       Detected version, if determinable
     */
    Optional<String> detectVersion(ProjectGraph graph);

    /**
     * Detect the specific directory supplying evidence for this pack in a project.
     *
     * @param  graph Project graph
     * @return       Path to directory containing this pack's evidence, if found
     */
    default Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        return Optional.empty();
    }

    /** Detect distinct Maven application roots that own this family's source evidence. */
    default List<java.nio.file.Path> detectSourcePaths(ProjectGraph graph) {
        return detectSourcePath(graph).stream().toList();
    }

    /** Whether a selection with no resolved application directory must stop instead of scanning the workspace. */
    default boolean sourcePathRequired(ProjectGraph graph) {
        return false;
    }

    /**
     * Validate compatibility with other packs for mixed projects.
     *
     * @param  otherPack Another pack being considered
     * @return           true if these packs can coexist in the same migration
     */
    default boolean isCompatibleWith(MigrationPack otherPack) {
        return false; // By default, only one migration scope per run
    }
}
