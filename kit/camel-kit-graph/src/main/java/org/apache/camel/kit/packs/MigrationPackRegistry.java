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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Central registry for all migration packs.
 *
 * Implements the pack architecture from Issue #200: - Mule migration pack (enabled by default) - BizTalk migration pack
 * - Camel upgrade pack (2.x→4.x and 3.x→4.x) - Fuse migration pack (6.x and 7.x)
 *
 * Each pack manages its own: - Source detection - Parser integrations (registered through pack.yaml descriptors) -
 * Graph adapters - Version-specific rules - Migration guides
 *
 * Per maintainer review: Packs are registered through pack.yaml descriptors, not hardcoded here. The pack catalog
 * system loads them dynamically.
 */
public class MigrationPackRegistry {

    private static final List<MigrationPack> ALL_PACKS = new ArrayList<>();

    static {
        // Load packs dynamically via ServiceLoader
        // Pack implementations in separate modules (mule-migration-pack, biztalk-migration-pack, etc.)
        // provide META-INF/services/org.apache.camel.kit.packs.MigrationPack
        // Look the providers up beside this class, not through the thread context class loader: the Camel CLI
        // loads an installed plugin in its own loader while the context loader stays the host's, which leaves the
        // bundled packs invisible even though they ship in the same JAR.
        ServiceLoader.load(MigrationPack.class, MigrationPack.class.getClassLoader()).forEach(ALL_PACKS::add);

        // If no packs found via ServiceLoader, they may not be on the classpath yet
        // This is expected during development/testing
    }

    /**
     * Get all registered migration packs.
     *
     * @return Immutable list of all packs
     */
    public static List<MigrationPack> getAllPacks() {
        return List.copyOf(ALL_PACKS);
    }

    /**
     * Get packs that are enabled by default.
     *
     * @return List of default-enabled packs (currently just Mule per Issue #200)
     */
    public static List<MigrationPack> getDefaultPacks() {
        return ALL_PACKS.stream()
                .filter(MigrationPack::enabledByDefault)
                .toList();
    }

    /**
     * Find a pack by its ID.
     *
     * @param  packId Pack identifier (e.g., "mule", "biztalk", "camel-upgrade", "fuse")
     * @return        The pack, or empty if not found
     */
    public static Optional<MigrationPack> findById(String packId) {
        if (packId == null) {
            return Optional.empty();
        }
        String normalized = MigrationPackSelector.normalizePackId(packId);
        return ALL_PACKS.stream()
                .filter(pack -> pack.packId().equalsIgnoreCase(normalized)
                        || pack.packId().equalsIgnoreCase(packId))
                .findFirst();
    }

    /**
     * Get list of valid pack IDs for --source-platform option.
     *
     * @return List of valid values: ["auto", "mule", "biztalk", "camel-upgrade", "fuse"]
     */
    public static List<String> getValidPackIds() {
        List<String> ids = new ArrayList<>();
        ids.add("auto"); // Auto-detection mode
        ALL_PACKS.forEach(pack -> ids.add(pack.packId()));
        return ids;
    }

    /**
     * Create a pack selector with all registered packs.
     *
     * @return New selector instance
     */
    public static MigrationPackSelector createSelector() {
        return new MigrationPackSelector(ALL_PACKS);
    }
}
