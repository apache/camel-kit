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

import java.io.IOException;
import java.util.List;

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;

final class BobGeneratedAssetCleaner {

    private BobGeneratedAssetCleaner() {
    }

    static void deleteBob1Assets(InitContext ctx) throws IOException {
        // Retain upgrade cleanup after retiring the Bob 1 generator and descriptor.
        // Shared skills and custom_modes.yaml are replaced by Bob 2 generation.
        for (String target : List.of(
                ".bob/rules-camel-brainstorm-mode/interview-gates.md",
                ".bob/rules-camel-plan-mode/plan-structure.md",
                ".bob/rules-camel-implement-mode/implementation.md",
                ".bob/rules-camel-validate-mode/validation.md",
                ".bob/rules-camel-test-mode/testing.md")) {
            delete(ctx, target);
            delete(ctx, legacyModeRule(target));
        }
    }

    static void deleteLegacyModeRules(InitContext ctx) throws IOException {
        for (AgentDescriptor.TemplateInstall template : AgentRegistry.descriptor(ctx.agentName()).templates()) {
            if (isModeRule(template.target())) {
                delete(ctx, legacyModeRule(template.target()));
            }
        }
    }

    private static boolean isModeRule(String target) {
        return target.startsWith(".bob/rules-") && target.contains("-mode/");
    }

    private static String legacyModeRule(String target) {
        return target.replace("-mode/", "/");
    }

    private static void delete(InitContext ctx, String target) throws IOException {
        GeneratedAssetCleaner.deleteRegularFile(ctx, ctx.projectDir().resolve(target));
    }
}
