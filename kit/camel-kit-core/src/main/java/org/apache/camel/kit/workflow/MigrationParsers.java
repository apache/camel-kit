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
package org.apache.camel.kit.workflow;

import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.camel.kit.graph.GraphBuilder;
import org.apache.camel.kit.graph.parser.MigrationParser;
import org.apache.camel.kit.packs.MigrationPackRegistry;

/** Resolves migration parsers from the distribution's assembled catalog for a single graph build. */
public final class MigrationParsers {
    private MigrationParsers() {
    }

    public static GraphBuilder newGraphBuilder() throws IOException {
        return newGraphBuilder(null);
    }

    public static GraphBuilder newGraphBuilder(String requiredId) throws IOException {
        return newGraphBuilder(SkillCatalog.bundled(), requiredId);
    }

    public static GraphBuilder newGraphBuilder(SkillCatalog catalog, String requiredId) throws IOException {
        return newGraphBuilder(catalog, requiredId, null);
    }

    /** Build with providers from an already assembled distribution catalog, optionally limited to one pack. */
    public static GraphBuilder newGraphBuilder(SkillCatalog catalog, String requiredId, String selectedPack)
            throws IOException {
        Map<String, MigrationParser> parsers = new TreeMap<>();
        var available = catalog.providers(MigrationParser.class);
        if (requiredId != null && !available.containsKey(requiredId)) {
            throw new IOException(
                    "Required migration parser provider/" + requiredId + " is unavailable in this distribution");
        }
        for (var entry : available.entrySet()) {
            // A required parser is part of this graph build even when another selected pack owns
            // its binding. The catalog has already authorized that provider (including any
            // replacement). A replacement remains associated with the family of the original
            // binding; new contributions keep only their defining pack's identity.
            if (selectedPack != null && !selectedPack.equals(entry.getValue().pack())
                    && !entry.getKey().equals(requiredId)
                    && !selectedPack.equals(entry.getValue().replacesPack())) {
                continue;
            }
            parsers.put(entry.getKey(), entry.getValue().instantiate(entry.getKey(), MigrationParser.class));
        }
        return new GraphBuilder(parsers);
    }

    public static SkillCatalog catalogForPacks(Collection<String> packIds) throws IOException {
        return SkillCatalog.forPacks(packIds);
    }

    public static SkillCatalog catalogForAvailablePacks() throws IOException {
        return catalogForAvailablePacks(MigrationParsers.class.getClassLoader());
    }

    public static SkillCatalog catalogForAvailablePacks(ClassLoader runtimeLoader) throws IOException {
        // An assembled distribution catalog or a non-empty build selection marker is authoritative,
        // even when parser classes for omitted packs remain on the runtime classpath. An unselected
        // development classpath may compose all pack descriptors it actually provides.
        if (!SkillCatalog.distributionCatalogs(runtimeLoader).isEmpty()
                || !SkillCatalog.defaultCatalogs(runtimeLoader).isEmpty()) {
            return SkillCatalog.load(runtimeLoader);
        }
        var packIds = MigrationPackRegistry.getAllPacks().stream()
                .map(pack -> pack.packId())
                .toList();
        return catalogForPacks(packIds);
    }

    public static Set<String> availablePackIds(SkillCatalog catalog) throws IOException {
        return Set.copyOf(catalog.manifest().packs());
    }

}
