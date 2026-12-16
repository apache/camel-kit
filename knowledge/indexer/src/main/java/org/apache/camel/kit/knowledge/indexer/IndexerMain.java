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
package org.apache.camel.kit.knowledge.indexer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import org.apache.camel.kit.knowledge.embedding.OnnxEmbeddingProvider;
import org.apache.camel.kit.knowledge.indexer.domain.ApacheCamelDomain;
import org.apache.camel.kit.knowledge.indexer.domain.DocumentDomain;
import org.apache.camel.kit.knowledge.indexer.domain.GenericDocumentDomain;
import org.apache.camel.kit.knowledge.schema.KnowledgeFields;

import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.MultiTerms;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.store.FSDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * CLI entry point for building the Lucene knowledge index. Runs during CI/CD to produce the pre-built index artifact.
 *
 * Usage: java -cp indexer.jar org.apache.camel.kit.knowledge.indexer.IndexerMain [output-dir]
 *
 * System properties (override automatic path resolution): -Dindex.output=path Output directory for the Lucene index
 * -Dindex.resources=path Indexer resources directory (git repo clones, JIRA/CVE caches) -Dindex.cache=path document
 * cache directory
 *
 */
public class IndexerMain {

    private static final Logger LOG = LoggerFactory.getLogger(IndexerMain.class);

    public static void main(String[] args) throws Exception {
        // Resolve base directories. System properties override automatic resolution.
        Path classesDir = Path.of(
                IndexerMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path targetDir = classesDir.getParent();
        Path moduleDir = targetDir.getParent();

        Path outputDir = resolvePath("index.output",
                args.length > 0 ? args[0] : null,
                targetDir.resolve("knowledge-index").toString());

        Path cacheDir = resolvePath("index.cache",
                null,
                targetDir.resolve("doc-cache").toString());

        Path resourcesDir = resolvePath("index.resources",
                null,
                moduleDir.resolve("src/main/resources").toString());

        LOG.info("Building camel-kit knowledge index...");
        LOG.info("Output: {}", outputDir);
        LOG.info("Resources: {}", resourcesDir);
        LOG.info("Cache: {}", cacheDir);

        Files.createDirectories(outputDir);

        // Get collection metadata from system properties first
        String collectionId = System.getProperty("collection.id", "apache-camel");
        String collectionVersion = System.getProperty("collection.version",
                Instant.now().toString().substring(0, 19).replace(':', '-'));

        LOG.info("Collection ID: {}", collectionId);
        LOG.info("Collection Version: {}", collectionVersion);

        // Get and validate collection sources from system property
        String collectionSources = System.getProperty("collection.sources");
        if (collectionSources != null && !collectionSources.isBlank()) {
            // Validate user-provided sources is valid JSON array using org.json
            try {
                org.json.JSONArray sourcesArray = new org.json.JSONArray(collectionSources);
                // Re-serialize to ensure clean JSON
                collectionSources = sourcesArray.toString();
                LOG.info("Using user-provided collection sources: {}", collectionSources);
            } catch (org.json.JSONException e) {
                throw new IllegalArgumentException(
                        "Invalid collection.sources: must be a valid JSON array. Example: "
                                                   + "[{\"repo\":\"apache/camel\",\"branch\":\"main\"}]",
                        e);
            }
        }

        // Build domains based on collection ID and sources
        List<DocumentDomain> domains = buildDomains(cacheDir, resourcesDir, collectionId, collectionSources);

        // For apache-camel, always use built-in provenance (ignore user-provided sources)
        // For custom collections, sources were already validated above
        if ("apache-camel".equals(collectionId)) {
            collectionSources = buildDefaultCollectionSources(collectionId);
            LOG.info("Using built-in apache-camel sources: {}", collectionSources);
        }

        LOG.info("Loading embedding model...");
        OnnxEmbeddingProvider embeddingProvider = new OnnxEmbeddingProvider();
        EmbeddingCache embeddingCache = new EmbeddingCache(
                resourcesDir.resolve("apache-camel/embedding-cache"), embeddingProvider.modelId());
        IndexBuilder builder = new IndexBuilder(embeddingProvider, embeddingCache);
        int total = builder.buildWithCollectionMeta(outputDir, domains,
                collectionId, collectionVersion, collectionSources);

        // Write index file manifest for MCP server classpath extraction
        Path manifestPath = outputDir.resolve("INDEX_FILES");
        try (var stream = Files.list(outputDir)) {
            List<String> fileNames = stream
                    .filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> !n.equals("INDEX_FILES"))
                    .sorted()
                    .toList();
            Files.write(manifestPath, fileNames);
        }

        // Manifest skeleton for index distribution — the release workflow adds version/sha256/size
        writeManifestSkeleton(outputDir, embeddingProvider.modelId(), total,
                collectionId, collectionVersion, collectionSources);

        LOG.info("Index built successfully: {} documents in {} domains",
                total, domains.size());
    }

    /**
     * Writes {@code index.json} next to the index with the fields only the build knows (embedding model, doc count,
     * covered versions, build time, collection metadata). The release workflow enriches it with version, sha256, size,
     * and asset name.
     */
    private static void writeManifestSkeleton(
            Path outputDir, String embeddingModel, int docCount,
            String collectionId, String collectionVersion, String collectionSources)
            throws IOException {
        TreeSet<String> versions = new TreeSet<>();
        try (DirectoryReader reader = DirectoryReader.open(FSDirectory.open(outputDir))) {
            Terms terms = MultiTerms.getTerms(reader, KnowledgeFields.SOURCE_VERSION);
            if (terms != null) {
                TermsEnum te = terms.iterator();
                while (te.next() != null) {
                    versions.add(te.term().utf8ToString());
                }
            }
        }

        StringBuilder versionArray = new StringBuilder();
        for (String v : versions) {
            if (versionArray.length() > 0) {
                versionArray.append(',');
            }
            versionArray.append('"').append(v).append('"');
        }

        // Escape collection metadata for JSON
        String escapedCollectionId = collectionId.replace("\"", "\\\"");
        String escapedCollectionVersion = collectionVersion.replace("\"", "\\\"");
        // collection_sources is already JSON, so include it as-is
        String json = String.format(Locale.ROOT,
                "{%n  \"formatVersion\": 2,%n  \"embeddingDimensions\": 384,%n"
                                                 + "  \"embeddingModel\": \"%s\",%n  \"docCount\": %d,%n  \"camelVersions\": [%s],%n"
                                                 + "  \"collectionId\": \"%s\",%n  \"collectionVersion\": \"%s\",%n"
                                                 + "  \"collectionSources\": %s,%n"
                                                 + "  \"builtAt\": \"%s\"%n}%n",
                embeddingModel, docCount, versionArray,
                escapedCollectionId, escapedCollectionVersion, collectionSources,
                Instant.now());
        Files.writeString(outputDir.getParent().resolve("index.json"), json);
        LOG.info("Manifest skeleton written: {}", outputDir.getParent().resolve("index.json"));
    }

    private static Path resolvePath(String sysProp, String argValue, String defaultValue) {
        String value = System.getProperty(sysProp);
        if (value != null && !value.isBlank())
            return Path.of(value).toAbsolutePath();
        if (argValue != null && !argValue.isBlank())
            return Path.of(argValue).toAbsolutePath();
        return Path.of(defaultValue).toAbsolutePath();
    }

    private static List<DocumentDomain> buildDomains(
            Path cacheDir, Path resourcesDir, String collectionId,
            String collectionSources)
            throws IOException {
        List<DocumentDomain> domains = new ArrayList<>();

        if ("apache-camel".equals(collectionId)) {
            // Apache Camel collection uses hardcoded sources regardless of collection.sources
            // Reject user-provided sources for apache-camel to prevent misleading provenance
            if (collectionSources != null && !collectionSources.isBlank()) {
                LOG.warn("Ignoring collection.sources for apache-camel collection " +
                         "(uses hardcoded Apache Camel repositories)");
            }
            domains.add(new ApacheCamelDomain(cacheDir, resourcesDir));
            LOG.info("Building apache-camel collection with ApacheCamelDomain");
        } else {
            // Custom collections require collection.sources property
            if (collectionSources == null || collectionSources.isBlank()) {
                throw new IllegalArgumentException(
                        "Custom collection '" + collectionId + "' requires -Dcollection.sources property. " +
                                                   "Example: -Dcollection.sources='[{\"repo\":\"my-org/docs\",\"branch\":\"main\"}]'");
            }
            domains.add(new GenericDocumentDomain(cacheDir, resourcesDir, collectionId, collectionSources));
            LOG.info("Building custom collection '{}' with GenericDocumentDomain", collectionId);
        }

        return domains;
    }

    /**
     * Build default collection sources JSON for apache-camel collection. Returns a JSON array describing the sources
     * that were actually indexed.
     */
    private static String buildDefaultCollectionSources(String collectionId) {
        // Only apache-camel has default sources; custom collections require explicit sources
        if ("apache-camel".equals(collectionId)) {
            // ApacheCamelDomain indexes: apache/camel, apache/camel-quarkus,
            // apache/camel-spring-boot, and apache/camel-website (for release notes/advisories)
            return "[{\"repo\":\"apache/camel\"},{\"repo\":\"apache/camel-quarkus\"}," +
                   "{\"repo\":\"apache/camel-spring-boot\"},{\"repo\":\"apache/camel-website\"}]";
        } else {
            throw new IllegalArgumentException(
                    "Custom collection '" + collectionId + "' requires -Dcollection.sources property");
        }
    }
}
