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
package org.apache.camel.kit.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * OpenCode's supported project configuration files and JSONC parser.
 */
public final class OpenCodeProjectConfig {

    private static final List<String> FILES = List.of(
            "opencode.json",
            "opencode.jsonc",
            ".opencode/opencode.json",
            ".opencode/opencode.jsonc");

    private OpenCodeProjectConfig() {
    }

    public static List<Path> files(Path projectDir) {
        return FILES.stream().map(projectDir::resolve).toList();
    }

    /**
     * Existing configuration files (including dangling symbolic links) in precedence order. Files aliased through
     * symbolic links are one layer and keep only their highest-precedence name.
     */
    public static List<Path> existingFiles(Path projectDir) throws IOException {
        Map<Path, Path> byRealPath = new LinkedHashMap<>();
        for (Path candidate : files(projectDir)) {
            if (!Files.exists(candidate) && !Files.isSymbolicLink(candidate)) {
                continue;
            }
            Path key = Files.exists(candidate) ? candidate.toRealPath() : candidate;
            byRealPath.remove(key);
            byRealPath.put(key, candidate);
        }
        return List.copyOf(byRealPath.values());
    }

    public static ObjectMapper newJsonMapper() {
        return new ObjectMapper(
                JsonFactory.builder()
                        .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
                        .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
                        .build())
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public static void normalizeScalarPermission(ObjectNode config) {
        JsonNode permission = config.get("permission");
        if (permission != null && permission.isTextual()) {
            ObjectNode expanded = JsonNodeFactory.instance.objectNode();
            expanded.set("*", permission);
            config.set("permission", expanded);
        }
    }
}
