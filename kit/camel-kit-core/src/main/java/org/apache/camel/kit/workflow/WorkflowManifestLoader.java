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
import java.io.InputStream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;

/**
 * Loads the bundled Camel-Kit workflow manifest.
 */
public final class WorkflowManifestLoader {

    public static final String DEFAULT_RESOURCE = "workflow/camel-kit-workflow.yaml";

    private static final ObjectMapper OBJECT_MAPPER = SkillPack.YAML.copy()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

    private WorkflowManifestLoader() {
        // Utility class
    }

    public static WorkflowManifest loadDefault() throws IOException {
        return SkillCatalog.bundled().manifest().workflow();
    }

    public static WorkflowManifest load(String resourcePath) throws IOException {
        try (InputStream input = WorkflowManifestLoader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (input == null) {
                throw new IOException("Workflow manifest not found on classpath: " + resourcePath);
            }
            return load(input);
        }
    }

    public static WorkflowManifest load(InputStream input) throws IOException {
        if (input == null) {
            throw new IOException("Workflow manifest input stream must not be null");
        }
        WorkflowManifest manifest = OBJECT_MAPPER.readValue(input, WorkflowManifest.class);
        WorkflowManifestValidator.validateOrThrow(manifest);
        return manifest;
    }
}
