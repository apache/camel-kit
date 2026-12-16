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
package org.apache.camel.kit.generator;

public interface AgentGenerator {
    default void preflight(InitContext ctx) throws Exception {
        // Most generators do not need agent-specific validation before initialization starts.
    }

    /**
     * Runs the checks of {@link #preflight} without changing anything in the project, so a run can be previewed. A
     * generator whose preflight also invalidates assets on failure must override this with the checks alone.
     */
    default void validate(InitContext ctx) throws Exception {
        preflight(ctx);
    }

    /** Validate the host and plan its catalog once for this initialization or preview. */
    default Prepared prepareCatalog(InitContext ctx, boolean preview) throws Exception {
        if (preview) {
            validate(ctx);
        } else {
            preflight(ctx);
        }
        return new Prepared(ctx.files().planCatalog(ctx, preview), this);
    }

    /** The catalog and the host writer validated for that run. */
    record Prepared(CatalogUpdate catalog, AgentGenerator writer) {
        public void generate() throws Exception {
            catalog.generate(writer);
        }
    }

    void generate(InitContext ctx) throws Exception;
}
