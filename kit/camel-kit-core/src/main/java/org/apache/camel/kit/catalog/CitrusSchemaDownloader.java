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
package org.apache.camel.kit.catalog;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.camel.kit.generator.AtomicFileWriter;
import org.apache.camel.kit.util.ConfinedPaths;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Downloads and caches Citrus JSON schemas from Maven Central.
 */
public class CitrusSchemaDownloader {

    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final Path cacheDir;
    private final HttpClient httpClient;
    private final ObjectMapper mapper;

    public CitrusSchemaDownloader(Path cacheDir) {
        this(cacheDir, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    CitrusSchemaDownloader(Path cacheDir, HttpClient httpClient) {
        this.cacheDir = cacheDir;
        this.httpClient = httpClient;
        this.mapper = new ObjectMapper();
    }

    /**
     * Fetch Citrus schemas for a specific version. Downloads from Maven Central and extracts JSON schemas.
     *
     * @param  version      Citrus version (e.g., "4.9.2")
     * @param  forceRefresh force re-download even if cached
     * @return              the index.json content
     */
    public JsonNode fetchCitrusSchemas(String version, boolean forceRefresh) throws Exception {
        return fetchCitrusSchemas(version, forceRefresh, System.out::println);
    }

    public JsonNode fetchCitrusSchemas(String version, boolean forceRefresh, Consumer<String> log) throws Exception {
        Path citrusDir = getCitrusSchemasDir(version);
        ConfinedPaths.requireTree(cacheDir, citrusDir);
        Path indexFile = citrusDir.resolve("index.json");

        if (!forceRefresh && Files.exists(indexFile)) {
            return mapper.readTree(Files.readString(indexFile));
        }

        Files.createDirectories(citrusDir);

        // Download citrus-catalog-schema JAR
        String jarUrl = String.format(Locale.ROOT,
                "%s/org/citrusframework/citrus-catalog-schema/%s/citrus-catalog-schema-%s.jar",
                MAVEN_CENTRAL, version, version);

        log.accept("  Downloading Citrus schemas for version " + version + "...");

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(jarUrl))
                .timeout(TIMEOUT)
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofInputStream());

        if (response.statusCode() != 200) {
            response.body().close();
            throw new RuntimeException("Failed to download Citrus schemas: HTTP " + response.statusCode());
        }

        // Extract JSON schema files from JAR
        String schemaPrefix = "org/citrusframework/schema/citrus/" + version + "/";
        int fileCount = 0;

        try (ZipInputStream zis = new ZipInputStream(response.body())) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                // Extract files from org/citrusframework/schema/citrus/{version}/
                if (name.startsWith(schemaPrefix) && !entry.isDirectory()) {
                    String fileName = name.substring(schemaPrefix.length());
                    Path targetFile = citrusDir.resolve(fileName).normalize();
                    if (!targetFile.startsWith(citrusDir.normalize())) {
                        throw new RuntimeException(
                                "Refusing to extract Citrus schema outside cache directory: "
                                                   + name);
                    }

                    ConfinedPaths.requirePath(cacheDir, targetFile);
                    // Create parent directories if needed
                    Files.createDirectories(targetFile.getParent());

                    byte[] data = zis.readAllBytes();
                    AtomicFileWriter.write(targetFile, data);
                    fileCount++;
                }
            }
        }

        log.accept("    Extracted " + fileCount + " schema files");

        // Generate quick reference from schemas
        log.accept("    Generating quick reference...");
        CitrusSchemaProcessor processor = new CitrusSchemaProcessor();
        processor.generateQuickReference(citrusDir);

        if (Files.exists(indexFile)) {
            return mapper.readTree(Files.readString(indexFile));
        }

        return mapper.createObjectNode();
    }

    /**
     * Get the path to the cached Citrus schemas directory.
     */
    public Path getCitrusSchemasDir(String version) {
        ConfinedPaths.requireVersion(version);
        return cacheDir.resolve("citrus").resolve(version);
    }
}
