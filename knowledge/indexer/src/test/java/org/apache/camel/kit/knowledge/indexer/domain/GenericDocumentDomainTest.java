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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.camel.kit.knowledge.indexer.GitRepoFetcher;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.SystemReader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for GenericDocumentDomain to prevent: - Tag/branch checkout collisions - Duplicate citation IDs -
 * Incorrect file type filtering
 */
@Timeout(30)
@Isolated("tagAndBranchCheckoutsAreSeparate modifies JVM-wide SystemReader")
class GenericDocumentDomainTest {

    private static final PersonIdent IDENTITY = new PersonIdent("Test fixture", "fixture@example.invalid");

    @TempDir
    Path tempDir;

    private GitRepoFetcher fetcher;

    @BeforeEach
    void setup() throws Exception {
        fetcher = new GitRepoFetcher(tempDir.resolve("cache"));
    }

    /**
     * Regression test for file type filtering. *.md must match guide.md but NOT build.cmd
     */
    @Test
    void fileFilteringExcludesCommandFiles() throws Exception {
        // Create test directory with mixed file types
        Path testRepo = tempDir.resolve("test-repo");
        Files.createDirectories(testRepo.resolve("docs/nested"));
        Files.createDirectories(testRepo.resolve("ops"));
        Files.createDirectories(testRepo.resolve("scripts"));

        Files.writeString(testRepo.resolve("docs/guide.md"), "# Guide");
        Files.writeString(testRepo.resolve("docs/nested/tutorial.md"), "# Tutorial");
        Files.writeString(testRepo.resolve("ops/build.cmd"), "@echo off");
        Files.writeString(testRepo.resolve("scripts/deploy.cmd"), "deploy");
        Files.writeString(testRepo.resolve("README.md"), "# README");

        // Test listFilesRecursive - should match .md but not .cmd
        List<Path> mdFiles = fetcher.listFilesRecursive(testRepo, "*.md");
        assertEquals(3, mdFiles.size(), "Should find exactly 3 .md files");
        assertTrue(mdFiles.stream().allMatch(p -> p.toString().endsWith(".md")),
                "All results should end with .md");
        assertTrue(mdFiles.stream().noneMatch(p -> p.toString().endsWith(".cmd")),
                "No .cmd files should be matched");
    }

    /**
     * Regression test for tag → branch → tag collision. Tests that production directory naming with ref kind prevents
     * collisions when tag and branch have the same name. Uses GenericDocumentDomain.buildChunks() to exercise the
     * production cache decision. Installs a test-scoped JGit config to avoid writing to the global config.
     */
    @Test
    void tagAndBranchCheckoutsAreSeparate() throws Exception {
        // Create upstream repository with tag and branch named "release" containing different content
        Path upstreamPath = tempDir.resolve("test-upstream-repo");
        Git upstream = Git.init().setDirectory(upstreamPath.toFile())
                .setInitialBranch("main").call();
        try {
            Path workTree = upstream.getRepository().getWorkTree().toPath();

            // Create release branch with one content
            Files.writeString(workTree.resolve("guide.md"), "# Branch\nBranch content");
            upstream.add().addFilepattern(".").call();
            upstream.commit().setMessage("branch").setAuthor(IDENTITY).setCommitter(IDENTITY)
                    .setSign(false).setNoVerify(true).call();
            upstream.branchCreate().setName("release").call();

            // Switch back to main and create tag with different content
            Files.writeString(workTree.resolve("guide.md"), "# Tag\nTag content");
            upstream.add().addFilepattern(".").call();
            upstream.commit().setMessage("tag").setAuthor(IDENTITY).setCommitter(IDENTITY)
                    .setSign(false).setNoVerify(true).call();
            upstream.tag().setName("release").setAnnotated(true).setMessage("release")
                    .setTagger(IDENTITY).setSigned(false).call();

            // Set up test-local Git URL rewrite to redirect GitHub URL to local fixture
            String repoUrl = upstreamPath.toUri().toString();
            String githubUrl = "https://github.com/test-fixture-collision/test-repo";

            // Create test-scoped Git config under @TempDir
            Path configPath = tempDir.resolve("test-git-config");
            FileBasedConfig testConfig = new FileBasedConfig(configPath.toFile(), FS.DETECTED);
            testConfig.setString("url", repoUrl, "insteadOf", githubUrl);
            testConfig.save();

            // Install a SystemReader that uses the test config
            SystemReader originalReader = SystemReader.getInstance();
            SystemReader testReader = new SystemReader.Delegate(originalReader) {
                @Override
                public FileBasedConfig openSystemConfig(org.eclipse.jgit.lib.Config parent, FS fs) {
                    return testConfig;
                }

                @Override
                public FileBasedConfig openUserConfig(org.eclipse.jgit.lib.Config parent, FS fs) {
                    return testConfig;
                }
            };
            SystemReader.setInstance(testReader);

            try {
                // Build chunks through GenericDocumentDomain (production path)
                // Read 1: Tag
                GenericDocumentDomain tagDomain = new GenericDocumentDomain(
                        tempDir.resolve("cache"),
                        tempDir.resolve("resources"),
                        "test-collection",
                        "[{\"repo\":\"test-fixture-collision/test-repo\",\"tag\":\"release\"}]");
                List<DocumentChunk> tagChunks = tagDomain.buildChunks();
                assertEquals(1, tagChunks.size(), "Should find one section in tag");
                assertTrue(tagChunks.get(0).content().contains("Tag content"),
                        "First read (tag) should have tag content");

                // Read 2: Branch
                GenericDocumentDomain branchDomain = new GenericDocumentDomain(
                        tempDir.resolve("cache"),
                        tempDir.resolve("resources"),
                        "test-collection",
                        "[{\"repo\":\"test-fixture-collision/test-repo\",\"branch\":\"release\"}]");
                List<DocumentChunk> branchChunks = branchDomain.buildChunks();
                assertEquals(1, branchChunks.size(), "Should find one section in branch");
                assertTrue(branchChunks.get(0).content().contains("Branch content"),
                        "Second read (branch) should have branch content");

                // Read 3: Tag again - must still have tag content (ref kind prevents collision)
                GenericDocumentDomain tagDomain2 = new GenericDocumentDomain(
                        tempDir.resolve("cache"),
                        tempDir.resolve("resources"),
                        "test-collection",
                        "[{\"repo\":\"test-fixture-collision/test-repo\",\"tag\":\"release\"}]");
                List<DocumentChunk> tagChunks2 = tagDomain2.buildChunks();
                assertEquals(1, tagChunks2.size(), "Should find one section in tag (second read)");
                assertTrue(tagChunks2.get(0).content().contains("Tag content"),
                        "Third read (tag again) must have tag content (ref kind prevents collision)");

            } finally {
                // Restore original SystemReader
                SystemReader.setInstance(originalReader);
            }

        } finally {
            upstream.close();
        }
    }

    /**
     * Regression test for duplicate citation IDs. Verifies that chunk ID encoding preserves: case-sensitive paths
     * (docs/API.md vs docs/api.md), ref kind (tag vs branch with same name), refs with slashes, different repos,
     * section positions (C++ vs C#), and path underscores (docs/setup.md vs docs_2f_setup.md).
     */
    @Test
    void citationIdsAreUniqueAcrossPaths() throws Exception {
        // Access the private chunkId method via reflection to test production encoding
        GenericDocumentDomain domain = new GenericDocumentDomain(
                tempDir.resolve("cache"),
                tempDir.resolve("resources"),
                "test-collection",
                "[]");

        java.lang.reflect.Method chunkIdMethod = GenericDocumentDomain.class.getDeclaredMethod(
                "chunkId", String.class, String.class, int.class, String.class, String.class, String.class);
        chunkIdMethod.setAccessible(true);

        // Test cases: [path, slug, sectionIndex, repo, ref, refKind] - must all produce unique IDs
        Object[][] testCases = {
                {"docs/setup.md", "setup", 0, "sample-team/manual", "v1.0", "tag"},
                {"docs/setup.md", "setup", 0, "sample/team-manual", "v1.0", "tag"}, // Different repo
                {"docs/setup.md", "setup", 0, "sample/repo", "v1.0", "tag"},
                {"docs-setup.md", "setup", 0, "sample/repo", "v1.0", "tag"}, // Different path
                {"guide.md", "intro", 0, "sample/repo", "release/v1", "branch"}, // Ref with /
                {"guide.md", "intro", 0, "sample/repo", "release", "tag"}, // Same ref, different kind
                {"guide.md", "intro", 0, "sample/repo", "release", "branch"}, // Same ref, different kind
                {"docs/api.md", "api", 0, "sample/repo", "v1.0", "tag"}, // Lowercase path
                {"docs/API.md", "api", 0, "sample/repo", "v1.0", "tag"}, // Uppercase - Git case-sensitive
                {"guide.adoc", "intro", 0, "sample/repo", "v1.0", "tag"}, // Different extension
                {"nested/guide.md", "intro", 0, "sample/repo", "v1.0", "tag"}, // Nested path
                // Section position tests - same slug, different positions
                {"guide.md", "c", 0, "sample/repo", "v1.0", "tag"}, // First section with slug "c" (C++)
                {"guide.md", "c", 1, "sample/repo", "v1.0", "tag"}, // Second section with slug "c" (C#)
                // Path encoding tests - underscores in filenames
                {"docs_2f_setup.md", "setup", 0, "sample/repo", "v1.0", "tag"}, // Path with literal _2f_
                {"user_guide.md", "intro", 0, "sample/repo", "v1.0", "tag"}, // Path with underscore
                {"user/guide.md", "intro", 0, "sample/repo", "v1.0", "tag"}, // Path with /
                // Field boundary tests - hyphens in refs and paths
                {"qa-guide.md", "config", 0, "sample/repo", "release", "branch"}, // Path with hyphen
                {"guide.md", "config", 0, "sample/repo", "release-qa", "branch"} // Ref with hyphen
        };

        Set<String> ids = new HashSet<>();
        for (Object[] testCase : testCases) {
            String id = (String) chunkIdMethod.invoke(domain,
                    testCase[0], // relativePath
                    testCase[1], // slug
                    testCase[2], // sectionIndex
                    testCase[3], // repo
                    testCase[4], // ref
                    testCase[5]); // refKind

            assertTrue(ids.add(id), "Duplicate ID detected: " + id +
                                    " for path=" + testCase[0] + ", slug=" + testCase[1] +
                                    ", sectionIndex=" + testCase[2] + ", repo=" + testCase[3] +
                                    ", ref=" + testCase[4] + ", refKind=" + testCase[5]);

            // Verify case preservation (no lowercasing)
            if (testCase[0].equals("docs/API.md")) {
                assertTrue(id.contains("API"), "ID must preserve uppercase: " + id);
            }
            // Verify ref kind is included
            assertTrue(id.contains((String) testCase[5]), "ID must include ref kind: " + id);
            // Verify section index is included
            assertTrue(id.contains("-" + testCase[2]), "ID must include section index: " + id);
        }

        assertEquals(testCases.length, ids.size(), "All generated IDs must be unique");
    }
}
