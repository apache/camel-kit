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
package org.apache.camel.kit.packs.biztalk;

import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.adapter.biztalk.BizTalkGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * BizTalk migration pack - handles Microsoft BizTalk Server to Apache Camel migration.
 *
 * This pack is responsible for: - Detecting BizTalk projects (.odx, .btm, .btp files) - Parsing BizTalk orchestrations,
 * maps, pipelines, and bindings - Providing BizTalk→Camel component mappings - Version-specific migration rules
 *
 * Uses same public hooks as Mule migration per Issue #200.
 */
public class BizTalkMigrationPack implements MigrationPack {

    private final BizTalkGraphAdapter graphAdapter = new BizTalkGraphAdapter();

    @Override
    public String packId() {
        return "biztalk";
    }

    @Override
    public String displayName() {
        return "Microsoft BizTalk Migration";
    }

    @Override
    public List<String> supportedVersions() {
        return List.of("2006", "2009", "2010", "2013", "2016", "2020");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        // Check for BizTalk-specific indicators
        double confidence = 0.0;

        // Check for BizTalk orchestrations
        int orchs = graph.findByType(BizTalkGraphAdapter.ORCHESTRATION).size();
        if (orchs > 0) {
            confidence += 0.4;
        }

        // Check for BizTalk maps
        int maps = graph.findByType(BizTalkGraphAdapter.MAP).size();
        if (maps > 0) {
            confidence += 0.3;
        }

        // Check for BizTalk pipelines
        int pipelines = graph.findByType(BizTalkGraphAdapter.PIPELINE).size();
        if (pipelines > 0) {
            confidence += 0.3;
        }

        return Math.min(confidence, 1.0);
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Parsers registered via pack.yaml descriptor
        // See biztalk-migration-pack/src/main/resources/META-INF/camel-kit/packs/biztalk/pack.yaml
        return List.of(
                "skills/camel-migrate/guides/biztalk-phase1.md",
                "skills/camel-migrate/guides/biztalk-phase2.md",
                "skills/camel-migrate/guides/biztalk-component-mapping.md",
                "skills/camel-migrate/guides/biztalk-expression-mapping.md",
                "skills/camel-migrate/guides/biztalk-map-conversion.md",
                "skills/camel-migrate/guides/biztalk-pipeline-mapping.md");
    }

    @Override
    public boolean enabledByDefault() {
        // BizTalk requires explicit selection (Mule is default per Issue #200)
        return false;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        // BizTalk version detection would require analyzing specific file formats
        // or project properties - simplified for now
        return Optional.empty();
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectory(
                graph,
                BizTalkGraphAdapter.ORCHESTRATION,
                BizTalkGraphAdapter.MAP,
                BizTalkGraphAdapter.PIPELINE,
                BizTalkGraphAdapter.ADAPTER);
    }
}
