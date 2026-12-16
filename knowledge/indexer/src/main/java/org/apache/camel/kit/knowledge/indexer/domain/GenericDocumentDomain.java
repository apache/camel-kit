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
package org.apache.camel.kit.knowledge.indexer.domain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.camel.kit.knowledge.indexer.GitRepoFetcher;
import org.apache.camel.kit.knowledge.indexer.chunker.SectionChunker;
import org.apache.camel.kit.knowledge.indexer.chunker.SectionChunker.Section;
import org.apache.camel.kit.knowledge.indexer.parser.AsciidocConverter;
import org.apache.camel.kit.knowledge.schema.DomainMetadata;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Generic documentation domain that reads from collection.sources property. Supports arbitrary Git repositories with
 * AsciiDoc or Markdown content.
 *
 * <p>
 * Source format: JSON array of repository objects with repo, branch (optional), tag (optional). Example:
 * {@code [{"repo":"my-org/docs","branch":"main"},{"repo":"other/repo","tag":"v1.0"}]}
 */
public class GenericDocumentDomain implements DocumentDomain {

    private static final Logger LOG = LoggerFactory.getLogger(GenericDocumentDomain.class);

    private final String collectionId;
    private final String collectionSources;
    private final GitRepoFetcher repoFetcher;
    private final AsciidocConverter adocConverter;
    private final SectionChunker sectionChunker;
    private final Path reposDir;

    /**
     * @param cacheDir          base cache directory
     * @param resourcesDir      base resources directory for git clones
     * @param collectionId      collection identifier
     * @param collectionSources JSON array of source repositories to index
     */
    public GenericDocumentDomain(Path cacheDir, Path resourcesDir,
                                 String collectionId, String collectionSources) throws IOException {
        this.collectionId = collectionId;
        this.collectionSources = collectionSources;
        this.reposDir = resourcesDir.resolve(collectionId + "/repos");
        Files.createDirectories(reposDir);

        this.repoFetcher = new GitRepoFetcher(reposDir);
        this.adocConverter = new AsciidocConverter();
        this.sectionChunker = new SectionChunker();
    }

    @Override
    public DomainMetadata metadata() {
        return new DomainMetadata(
                collectionId,
                collectionId + "_docs",
                "Custom documentation collection: " + collectionId,
                false,  // Not Apache Camel
                false); // No default domain
    }

    @Override
    public List<DocumentChunk> buildChunks() throws IOException, InterruptedException {
        List<DocumentChunk> chunks = new ArrayList<>();

        // Parse collection.sources JSON array
        JSONArray sourcesArray = new JSONArray(collectionSources);
        LOG.info("Building {} collection from {} source(s)", collectionId, sourcesArray.length());

        for (int i = 0; i < sourcesArray.length(); i++) {
            JSONObject source = sourcesArray.getJSONObject(i);
            String repo = source.getString("repo");
            String branch = source.optString("branch", null);
            String tag = source.optString("tag", null);

            // Determine ref and whether it's a tag
            String ref = tag != null ? tag : (branch != null ? branch : "main");
            boolean isTag = tag != null;

            // Use hash of repo URL to ensure distinct checkouts for different repositories
            // This prevents collision between repos like "sample-team/manual" and "sample/team-manual"
            // Include ref kind to prevent branch/tag collision (same name, different commits)
            String repoHash = Integer.toHexString(repo.hashCode());
            String refKind = isTag ? "tag" : "branch";
            String localName = collectionId + "-" + repo.replace("/", "-") + "-" + repoHash + "-" + refKind + "-" + ref;

            LOG.info("  Fetching {}: {} @ {}", repo, ref, (isTag ? "tag" : "branch"));

            try {
                Path repoPath = repoFetcher.fetchRepo(
                        "https://github.com/" + repo + ".git", ref, localName, isTag);

                // Index all .adoc and .md files recursively (walk entire tree)
                List<Path> adocFiles = repoFetcher.listFilesRecursive(repoPath, "*.adoc");
                List<Path> mdFiles = repoFetcher.listFilesRecursive(repoPath, "*.md");

                LOG.info("  Found {} .adoc and {} .md files in {}",
                        adocFiles.size(), mdFiles.size(), repo);

                // Process AsciiDoc files
                for (Path file : adocFiles) {
                    chunks.addAll(convertAndChunk(file, repo, ref, refKind, "adoc", repoPath));
                }

                // Process Markdown files
                for (Path file : mdFiles) {
                    chunks.addAll(convertAndChunk(file, repo, ref, refKind, "markdown", repoPath));
                }

            } catch (IOException e) {
                LOG.error("  Failed to fetch {}: {}", repo, e.getMessage());
                throw new IOException("Failed to fetch source repository: " + repo, e);
            }
        }

        LOG.info("Built {} total chunks for collection {}", chunks.size(), collectionId);
        return chunks;
    }

    /**
     * Convert a file to markdown and chunk by sections.
     */
    private List<DocumentChunk> convertAndChunk(
            Path file, String repo, String ref, String refKind, String fileType,
            Path repoRoot)
            throws IOException {
        List<DocumentChunk> chunks = new ArrayList<>();

        String fileName = file.getFileName().toString();

        // Skip Antora includes/nav files
        if (fileName.startsWith("_") || fileName.startsWith("nav")) {
            return chunks;
        }

        // Get repository-relative path including extension for unique IDs
        String relativePath = repoRoot.relativize(file).toString();

        try {
            String markdown;
            if ("adoc".equals(fileType)) {
                // Convert AsciiDoc to Markdown
                Path partialsDir = file.getParent().resolve("../partials");
                Path examplesDir = file.getParent().resolve("../examples");
                markdown = adocConverter.toMarkdown(file, partialsDir, examplesDir);
            } else {
                // Read Markdown as-is
                markdown = Files.readString(file);
            }

            // Chunk by sections
            List<Section> sections = sectionChunker.chunk(markdown);

            for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
                Section section = sections.get(sectionIndex);
                String slug = slugify(section.title());
                // Include section position to ensure uniqueness when slugs collide (e.g., "C++" and "C#" both -> "c")
                String id = chunkId(relativePath, slug, sectionIndex, repo, ref, refKind);

                chunks.add(new DocumentChunk(
                        id,
                        collectionId,  // source
                        "document",    // docType
                        null,          // version (custom collections are unversioned)
                        null,          // versionNumeric
                        null,          // component
                        section.title(),
                        section.content(),
                        null,          // runtimes
                        null,          // jiraIds
                        null,          // erratumId
                        null,          // advisoryType
                        null,          // severity
                        null,          // cveIds
                        null           // fixedVersions
                ));
            }

            LOG.info("    Chunked {}: {} sections", fileName, sections.size());

        } catch (Exception e) {
            LOG.warn("    Failed to convert {}: {} (skipping)", fileName, e.getMessage());
        }

        return chunks;
    }

    /**
     * Generate a unique chunk ID including repository-relative path and extension. Encodes all path components to
     * preserve identity: sample-team/manual vs sample/team-manual, docs/setup.md vs docs-setup.md, branch vs tag with
     * same name, case-sensitive paths like docs/API.md vs docs/api.md.
     */
    private String chunkId(
            String relativePath, String slug, int sectionIndex, String repo, String ref, String refKind) {
        // Encode all separators and field boundaries to preserve distinct identities
        // Do NOT lowercase - Git paths and refs are case-sensitive
        // Encode underscores first to prevent collision (e.g., "docs/setup.md" vs "docs_2f_setup.md")
        // Encode hyphens to prevent field boundary collision (ref="release-qa" + path="guide.md"
        // vs ref="release" + path="qa-guide.md")
        String encodedRepo = repo
                .replace("_", "_5f_")  // Underscore (must be first)
                .replace("-", "_2d_")  // Hyphen (field boundary separator)
                .replace("/", "_2f_"); // Repository path separator
        String encodedRef = ref
                .replace("_", "_5f_")  // Underscore (must be first)
                .replace("-", "_2d_")  // Hyphen (field boundary separator)
                .replace("/", "_2f_"); // Ref might contain /
        String encodedPath = relativePath
                .replace("_", "_5f_")  // Underscore (must be first)
                .replace("-", "_2d_")  // Hyphen (field boundary separator)
                .replace("/", "_2f_")  // File path separator
                .replace(".", "_2e_"); // File extension separator

        return String.format(Locale.ROOT, "%s-%s-%s-%s-%s-%s-%d",
                collectionId,
                encodedRepo,
                refKind,
                encodedRef,
                encodedPath,
                slug,
                sectionIndex);
    }

    /**
     * Slugify a string for use in chunk IDs.
     */
    private static String slugify(String text) {
        if (text == null)
            return "unknown";
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }
}
