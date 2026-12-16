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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.kit.config.DistributionConfig;

class VersionPlaceholderResolver {

    private static final Pattern INSTALL_TIME_PLACEHOLDER = Pattern.compile("(?<!\\{)\\{([A-Z0-9_]+)\\}(?!\\})");

    void substitute(Path mdFile) throws IOException {
        substitute(mdFile, DistributionConfig.loadFromClasspathOrDefaults());
    }

    void substitute(Path mdFile, DistributionConfig dist) throws IOException {
        substitute(mdFile, dist, null);
    }

    void substitute(Path mdFile, DistributionConfig dist, String commandPrefix) throws IOException {
        String content = Files.readString(mdFile);
        Map<String, String> versionData = buildVersionTemplateData(dist);
        if (commandPrefix != null) {
            versionData.put("COMMAND_PREFIX", commandPrefix);
        }

        Matcher matcher = INSTALL_TIME_PLACEHOLDER.matcher(content);
        StringBuffer rendered = new StringBuffer(content.length());
        boolean changed = false;
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = versionData.get(key);
            if (value == null) {
                matcher.appendReplacement(rendered, Matcher.quoteReplacement(matcher.group()));
            } else {
                matcher.appendReplacement(rendered, Matcher.quoteReplacement(value));
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        matcher.appendTail(rendered);
        AtomicFileWriter.write(mdFile, rendered.toString());
    }

    static Map<String, String> buildVersionTemplateData(DistributionConfig dist) {
        Map<String, String> data = new java.util.LinkedHashMap<>();
        data.put("CAMEL_VERSION", dist.camelMainVersion());
        data.put("MAVEN_DEPENDENCY_PLUGIN_VERSION", dist.mavenDependencyPluginVersion());
        data.put("CAMEL_MAIN_VERSION", dist.camelMainVersion());
        data.put("CAMEL_SPRINGBOOT_VERSION", dist.camelSpringbootVersion());
        data.put("CAMEL_QUARKUS_VERSION", dist.camelQuarkusVersion());
        data.put("SPRINGBOOT_BOM_VERSION", dist.springbootBomVersion());
        data.put("SPRING_BOOT_VERSION", dist.springBootVersion());
        data.put("QUARKUS_PLATFORM_VERSION", dist.quarkusPlatformVersion());
        data.put("CAMEL_MAIN_SUPPORTED", dist.camelMainSupported());
        data.put("CAMEL_SPRINGBOOT_SUPPORTED", dist.camelSpringbootSupported());
        data.put("CAMEL_QUARKUS_SUPPORTED", dist.camelQuarkusSupported());
        data.put("CAMEL_MCP_VERSION", dist.camelMcpVersion());
        data.put("KNOWLEDGE_GROUP_ID", dist.knowledgeMcpGroupId());
        data.put("KNOWLEDGE_VERSION", dist.knowledgeMcpVersion());
        data.put("CITRUS_MCP_VERSION", dist.citrusMcpVersion());
        data.put("CAMEL_MCP_REPOS", dist.camelMcpRepos());
        data.put("KNOWLEDGE_MCP_REPOS", dist.knowledgeMcpRepos());
        data.put("CITRUS_MCP_REPOS", dist.citrusMcpRepos());
        data.put("CAMEL_CATALOG_REPOS", dist.camelCatalogRepos());

        data.put("QUARKUS_PLATFORM_TABLE", mappingTable(dist.quarkusPlatformMappings()));
        data.put("SPRING_BOOT_VERSION_TABLE", mappingTable(dist.springBootMappings()));
        data.put("FORAGE_VERSION_TABLE", mappingTable(dist.forageVersionMappings()));
        return data;
    }

    private static String mappingTable(Map<String, String> mappings) {
        StringBuilder table = new StringBuilder();
        for (var entry : mappings.entrySet()) {
            table.append("| ").append(entry.getKey())
                    .append(" | ").append(entry.getValue())
                    .append(" |\n");
        }
        return table.toString().stripTrailing();
    }
}
