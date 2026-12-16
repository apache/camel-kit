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
package org.apache.camel.kit.knowledge.mcp;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Unit tests for the manifest-based index resolver, using file and loopback HTTP fixtures.
 */
class IndexDownloaderTest {

    @TempDir
    Path tmp;

    private Path publishDir;
    private Path cacheDir;
    private Path localIndexDir;

    private IndexDownloader downloader(String path, String url) {
        return new IndexDownloader(config(path, url));
    }

    private IndexResolverConfig config(String path, String url) {
        return new IndexResolverConfig() {
            @Override
            public Optional<String> path() {
                return Optional.ofNullable(path);
            }

            @Override
            public Optional<String> url() {
                return Optional.of(url != null ? url : "file://" + publishDir.resolve("index.json"));
            }

            @Override
            public String releasesUrl() {
                return "http://unused.invalid/releases";
            }

            @Override
            public Optional<String> version() {
                return Optional.empty();
            }

            @Override
            public String cacheDir() {
                return cacheDir + "-legacy";
            }

            @Override
            public Optional<String> v2CacheDir() {
                return Optional.of(cacheDir.toString());
            }

            @Override
            public String collectionId() {
                return "apache-camel";
            }

            @Override
            public boolean allowFallback() {
                return false;
            }
        };
    }

    /** Creates a minimal valid Lucene index with a marker field for test verification. */
    private void createMinimalLuceneIndex(Path indexDir, String marker) throws Exception {
        LuceneTestFixtures.createMinimalIndex(indexDir, marker);
    }

    /** Reads the marker field from a Lucene index for test verification. */
    private String readIndexMarker(Path indexDir) throws Exception {
        return LuceneTestFixtures.readMarker(indexDir);
    }

    /** Publishes a test index release (zip + manifest) into publishDir; returns the manifest URL. */
    private String publish(String version, String content, String sha256Override) throws Exception {
        publishDir = tmp.resolve("publish");
        Files.createDirectories(publishDir);
        cacheDir = tmp.resolve("cache");

        Path zip = publishDir.resolve("knowledge-index.zip");
        try {
            // Create a real Lucene index for the fixture
            // Use a sanitized directory name for the index source to avoid filesystem issues
            String safeVersion = version.replaceAll("[^a-zA-Z0-9._-]", "_");
            Path indexSource = tmp.resolve("index-source-" + safeVersion);
            createMinimalLuceneIndex(indexSource, content);

            // Package the index into a zip
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip))) {
                java.nio.file.Files.walk(indexSource).filter(Files::isRegularFile).forEach(file -> {
                    try {
                        String relativePath = indexSource.relativize(file).toString();
                        zos.putNextEntry(new ZipEntry("knowledge-index/" + relativePath));
                        Files.copy(file, zos);
                        zos.closeEntry();
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
            }
        } catch (Exception e) {
            // For invalid versions that can't create a Lucene index, create a minimal zip
            // The downloader will reject it anyway, but we need a valid zip for the test
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip))) {
                zos.putNextEntry(new ZipEntry("knowledge-index/_metadata"));
                zos.write(content.getBytes());
                zos.closeEntry();
            }
        }

        String sha = sha256Override != null
                ? sha256Override
                : HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(zip)));
        Files.writeString(publishDir.resolve("index.json"), new ObjectMapper().createObjectNode()
                .put("version", version).put("sha256", sha).put("asset", "knowledge-index.zip")
                .put("embeddingModel", "granite-embedding-small-english-r2-q8").toString());
        return "file://" + publishDir.resolve("index.json");
    }

    @Test
    void incompatibleEmbeddingModelKeepsTheWorkingIndex() throws Exception {
        String url = publish("v1", "working-index", null);
        Path working = downloader(null, url).resolve().dir();
        publish("v2", "incompatible-index", null);
        Path manifest = publishDir.resolve("index.json");
        ObjectNode document = (ObjectNode) new ObjectMapper().readTree(Files.readString(manifest));
        document.put("embeddingModel", "another-embedding-model");
        Files.writeString(manifest, document.toString());

        assertEquals(working, downloader(null, url).resolve().dir());
        assertEquals("v1", Files.readString(cacheDir.resolve("current")));
        assertFalse(Files.exists(cacheDir.resolve("v2")));
    }

    @Test
    void unsupportedIndexFormatKeepsTheWorkingIndex() throws Exception {
        String url = publish("v1", "working-index", null);
        Path working = downloader(null, url).resolve().dir();
        publish("v2", "future-index", null);
        Path manifest = publishDir.resolve("index.json");
        ObjectNode document = (ObjectNode) new ObjectMapper().readTree(Files.readString(manifest));
        document.put("formatVersion", 99);
        Files.writeString(manifest, document.toString());

        assertEquals(working, downloader(null, url).resolve().dir());
        assertEquals("v1", Files.readString(cacheDir.resolve("current")));
        assertFalse(Files.exists(cacheDir.resolve("v2")));
    }

    @Test
    void explicitPathIsUsedDirectly() throws Exception {
        localIndexDir = tmp.resolve("local-index");
        Files.createDirectories(localIndexDir);
        cacheDir = tmp.resolve("cache");
        publishDir = tmp.resolve("publish");

        IndexDownloader.ResolvedIndex resolved = downloader(localIndexDir.toString(), null).resolve();

        assertEquals(localIndexDir.toAbsolutePath(), resolved.dir());
        assertFalse(resolved.temporary());
        assertFalse(Files.exists(cacheDir.resolve("current")), "Path mode must not touch the cache");
    }

    @Test
    void downloadVerifySwapAndReuse() throws Exception {
        String url = publish("2026.07.06", "index-bytes", null);

        IndexDownloader.ResolvedIndex first = downloader(null, url).resolve();
        assertEquals(cacheDir.resolve("2026.07.06"), first.dir());
        assertEquals("index-bytes", readIndexMarker(first.dir()),
                "Top-level zip dir must be stripped");
        assertEquals("2026.07.06", Files.readString(cacheDir.resolve("current")).trim());

        // Second resolve: same version — must reuse the cache without re-downloading
        Files.delete(publishDir.resolve("knowledge-index.zip"));
        IndexDownloader.ResolvedIndex second = downloader(null, url).resolve();
        assertEquals(first.dir(), second.dir());
    }

    @Test
    void sha256MismatchIsRejectedAndCacheUntouched() throws Exception {
        String url = publish("2026.07.06", "index-bytes", "0".repeat(64));

        assertThrows(IOException.class, () -> downloader(null, url).resolve());
        assertFalse(Files.exists(cacheDir.resolve("2026.07.06")), "Corrupted download must not be installed");
        assertFalse(Files.exists(cacheDir.resolve("current")));
    }

    @Test
    void unreachableUrlFallsBackToCachedVersion() throws Exception {
        String url = publish("2026.07.06", "index-bytes", null);
        downloader(null, url).resolve();

        String deadUrl = "file://" + publishDir.resolve("missing.json");
        IndexDownloader.ResolvedIndex resolved = downloader(null, deadUrl).resolve();
        assertEquals(cacheDir.resolve("2026.07.06"), resolved.dir());
    }

    @Test
    void unreachableUrlWithEmptyCacheFailsWithClearError() throws Exception {
        publishDir = tmp.resolve("publish");
        Files.createDirectories(publishDir);
        cacheDir = tmp.resolve("cache");

        String deadUrl = "file://" + publishDir.resolve("missing.json");
        IOException e = assertThrows(IOException.class, () -> downloader(null, deadUrl).resolve());
        assertTrue(e.getMessage().contains("knowledge.index.path"),
                "Error must point the user at the escape hatches: " + e.getMessage());
    }

    @Test
    void nonLoopbackHttpManifestIsRejected() throws Exception {
        publishDir = tmp.resolve("publish");
        Files.createDirectories(publishDir);
        cacheDir = tmp.resolve("cache");

        IOException e = assertThrows(IOException.class,
                () -> downloader(null, "http://example.org/index.json").resolve());
        boolean refused = false;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains("cleartext http")) {
                refused = true;
                break;
            }
        }
        assertTrue(refused, "A remote http manifest must be refused over cleartext: " + e);
    }

    /** Asserts a cleartext-http refusal somewhere in the exception's cause chain. */
    private static void assertRefusedCleartext(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains("cleartext http")) {
                return;
            }
        }
        fail("Expected a cleartext-http refusal in the cause chain, got: " + thrown);
    }

    /** A manifest-less config that drives release discovery against the given endpoint. */
    private IndexResolverConfig discoveryConfig(String releasesUrl) {
        cacheDir = tmp.resolve("cache");
        return new IndexResolverConfig() {
            @Override
            public Optional<String> path() {
                return Optional.empty();
            }

            @Override
            public Optional<String> url() {
                return Optional.empty();
            }

            @Override
            public String releasesUrl() {
                return releasesUrl;
            }

            @Override
            public Optional<String> version() {
                return Optional.empty();
            }

            @Override
            public String cacheDir() {
                return cacheDir + "-legacy";
            }

            @Override
            public Optional<String> v2CacheDir() {
                return Optional.of(cacheDir.toString());
            }

            @Override
            public String collectionId() {
                return "apache-camel";
            }

            @Override
            public boolean allowFallback() {
                return false;
            }
        };
    }

    @Test
    void manifestRedirectToNonLoopbackHttpIsRejected() throws Exception {
        publishDir = tmp.resolve("publish");
        Files.createDirectories(publishDir);
        cacheDir = tmp.resolve("cache");
        HttpServer redirector = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        redirector.createContext("/", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", "http://example.org/index.json");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        redirector.start();
        try {
            String url = "http://127.0.0.1:" + redirector.getAddress().getPort() + "/index.json";
            assertRefusedCleartext(assertThrows(IOException.class, () -> downloader(null, url).resolve()));
            assertFalse(Files.exists(cacheDir.resolve("current")),
                    "a rejected loopback->remote-http redirect must not activate an index");
        } finally {
            redirector.stop(0);
        }
    }

    @Test
    void loopbackHttpRedirectIsFollowed() throws Exception {
        publish("2026.07.09", "redirect-followed", null);
        HttpServer backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        backend.createContext("/", exchange -> {
            try (exchange) {
                String name = exchange.getRequestURI().getPath().endsWith("index.json")
                        ? "index.json"
                        : "knowledge-index.zip";
                byte[] body = Files.readAllBytes(publishDir.resolve(name));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        backend.start();
        int backendPort = backend.getAddress().getPort();
        HttpServer redirector = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        redirector.createContext("/", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders()
                        .set("Location", "http://127.0.0.1:" + backendPort + exchange.getRequestURI().getPath());
                exchange.sendResponseHeaders(302, -1);
            }
        });
        redirector.start();
        try {
            String url = "http://127.0.0.1:" + redirector.getAddress().getPort() + "/index.json";
            IndexDownloader.ResolvedIndex resolved = downloader(null, url).resolve();
            assertEquals("redirect-followed", readIndexMarker(resolved.dir()),
                    "a loopback->loopback http redirect must be followed");
        } finally {
            redirector.stop(0);
            backend.stop(0);
        }
    }

    @Test
    void manifestRedirectKeepsConditionalRevalidation() throws Exception {
        publish("v1", "index-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            int backendPort = http.server.getAddress().getPort();
            HttpServer redirector = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            redirector.createContext("/", exchange -> {
                try (exchange) {
                    exchange.getResponseHeaders()
                            .set("Location", "http://127.0.0.1:" + backendPort + exchange.getRequestURI().getPath());
                    exchange.sendResponseHeaders(302, -1);
                }
            });
            redirector.start();
            try {
                String url = "http://127.0.0.1:" + redirector.getAddress().getPort() + "/index.json";
                Path installed = downloader(null, url).resolve().dir();
                assertEquals(1, http.downloads.get());
                assertNull(http.ifNoneMatch, "The first resolution has no validator to send");

                assertEquals(installed, downloader(null, url).resolve().dir(),
                        "a 304 behind the redirect must reuse the installed index");
                assertEquals("\"v1\"", http.ifNoneMatch, "If-None-Match must survive the validated redirect hop");
                assertEquals(1, http.notModified.get(), "the redirect target must answer 304");
                assertEquals(1, http.downloads.get(), "HTTP 304 must not download the archive again");
            } finally {
                redirector.stop(0);
            }
        }
    }

    @Test
    void releasesEndpointOverNonLoopbackHttpIsRejected() {
        IndexDownloader downloader = new IndexDownloader(discoveryConfig("http://example.org/releases"));
        assertRefusedCleartext(assertThrows(IOException.class, () -> downloader.resolve()));
        assertFalse(Files.exists(cacheDir.resolve("current")));
    }

    @Test
    void discoveredManifestUrlOverNonLoopbackHttpIsRejected() throws Exception {
        HttpServer releases = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        releases.createContext("/", exchange -> {
            try (exchange) {
                byte[] body = ("[{\"tag_name\":\"knowledge-index-v1-2026.07.09-000000\",\"draft\":false,"
                               + "\"prerelease\":false,\"assets\":[{\"name\":\"index.json\","
                               + "\"browser_download_url\":\"http://example.org/index.json\"}]}]")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        releases.start();
        try {
            String releasesUrl = "http://127.0.0.1:" + releases.getAddress().getPort() + "/releases";
            IndexDownloader downloader = new IndexDownloader(discoveryConfig(releasesUrl));
            assertRefusedCleartext(assertThrows(IOException.class, () -> downloader.resolve()));
            assertFalse(Files.exists(cacheDir.resolve("current")));
        } finally {
            releases.stop(0);
        }
    }

    @Test
    void resolvedArchiveUrlOverNonLoopbackHttpIsRejected() throws Exception {
        publishDir = tmp.resolve("publish");
        Files.createDirectories(publishDir);
        cacheDir = tmp.resolve("cache");
        Files.writeString(publishDir.resolve("index.json"), new ObjectMapper().createObjectNode()
                .put("version", "2026.07.09")
                .put("sha256", "0".repeat(64))
                .put("asset", "http://example.org/knowledge-index.zip")
                .put("embeddingModel", "granite-embedding-small-english-r2-q8").toString());
        String url = "file://" + publishDir.resolve("index.json");

        assertRefusedCleartext(assertThrows(IOException.class, () -> downloader(null, url).resolve()));
        assertFalse(Files.exists(cacheDir.resolve("2026.07.09")), "a rejected archive URL must not be installed");
    }

    @Test
    void newVersionReplacesOldAndPrunes() throws Exception {
        String url = publish("2026.07.01", "old-bytes", null);
        downloader(null, url).resolve();

        // Publish a newer version at the same URL
        publish("2026.07.08", "new-bytes", null);

        IndexDownloader.ResolvedIndex resolved = downloader(null, url).resolve();
        assertEquals(cacheDir.resolve("2026.07.08"), resolved.dir());
        assertEquals("new-bytes", readIndexMarker(resolved.dir()));
        assertTrue(Files.isDirectory(cacheDir.resolve("2026.07.01")), "Previous version is retained");
        assertEquals("2026.07.08", Files.readString(cacheDir.resolve("current")).trim());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedHttpUpdateRetriesUnchangedManifest(boolean corruptArchive) throws Exception {
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            Path first = downloader(null, http.url()).resolve().dir();
            assertEquals(first, downloader(null, http.url()).resolve().dir());
            assertEquals("\"v1\"", http.ifNoneMatch);
            assertEquals(1, http.notModified.get());
            assertEquals(1, http.downloads.get(), "HTTP 304 must reuse the installed index");
            String validator = Files.readString(cacheDir.resolve("etag"));

            publish("v2", "new-bytes", null);
            http.etag = "\"v2\"";
            http.assetStatus = corruptArchive ? 200 : 503;
            http.corruptArchive = corruptArchive;
            assertEquals(first, downloader(null, http.url()).resolve().dir(),
                    "A failed update must immediately serve the previous active index");
            assertEquals("v1", Files.readString(cacheDir.resolve("current")));
            assertEquals(validator, Files.readString(cacheDir.resolve("etag")));
            assertEquals("old-bytes", readIndexMarker(first));
            assertFalse(Files.exists(cacheDir.resolve("v2")));
            assertNoPartialFiles();

            http.assetStatus = 200;
            http.corruptArchive = false;
            Path recovered = downloader(null, http.url()).resolve().dir();
            assertEquals("\"v1\"", http.ifNoneMatch, "Failed v2 must not suppress the recovery download");
            assertEquals("new-bytes", readIndexMarker(recovered));
            assertEquals("v2", Files.readString(cacheDir.resolve("current")));
            assertEquals(recovered, downloader(null, http.url()).resolve().dir());
            assertEquals("\"v2\"", http.ifNoneMatch);
            assertEquals(2, http.notModified.get());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedMarkerReplacementPreservesPreviousCache(boolean atomicMoveUnsupported) throws Exception {
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            Path previous = downloader(null, http.url()).resolve().dir();
            String validator = Files.readString(cacheDir.resolve("etag"));
            publish("v2", "new-bytes", null);
            http.etag = "\"v2\"";
            IndexDownloader failing = new IndexDownloader(config(null, http.url())) {
                @Override
                void moveAtomically(Path source, Path target) throws IOException {
                    if (target.equals(cacheDir.resolve("current"))) {
                        assertEquals("v1", Files.readString(target));
                        assertEquals("v2", Files.readString(source));
                        if (atomicMoveUnsupported) {
                            throw new AtomicMoveNotSupportedException(source.toString(), target.toString(), "test");
                        }
                        throw new IOException("Marker replacement failed");
                    }
                    super.moveAtomically(source, target);
                }
            };
            assertEquals(previous, failing.resolve().dir(), "An unmarked download is not safe to serve");
            assertEquals("v1", Files.readString(cacheDir.resolve("current")));
            assertEquals(validator, Files.readString(cacheDir.resolve("etag")));
            assertNoPartialFiles();

            http.manifestStatus = 503;
            assertEquals(previous, downloader(null, http.url()).resolve().dir());
            assertEquals("old-bytes", readIndexMarker(previous));
            http.manifestStatus = 200;
            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url()).resolve().dir());
            assertEquals(2, http.downloads.get(), "Recovery reuses the fully downloaded inactive version");
        }
    }

    @Test
    void activationReplacesMarkerInsteadOfTruncatingIt() throws Exception {
        String url = publish("v1", "old-bytes", null);
        downloader(null, url).resolve();
        Path oldMarker = tmp.resolve("old-marker");
        Files.createLink(oldMarker, cacheDir.resolve("current"));

        publish("v2", "new-bytes", null);
        downloader(null, url).resolve();

        assertEquals("v1", Files.readString(oldMarker), "The previous marker inode must remain intact");
        assertEquals("v2", Files.readString(cacheDir.resolve("current")));
        assertNoPartialFiles();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"v2\"", "{"})
    void legacyOrIncompleteValidatorCannotSuppressUpdate(String staleValidator) throws Exception {
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            downloader(null, http.url()).resolve();
            Files.writeString(cacheDir.resolve("etag"), staleValidator);
            publish("v2", "new-bytes", null);
            http.etag = "\"v2\"";

            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url()).resolve().dir());
            assertNull(http.ifNoneMatch);
        }
    }

    @Test
    void validatorIsBoundToManifestUrl() throws Exception {
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            downloader(null, http.url()).resolve();
            publish("v2", "new-bytes", null);
            // A different manifest may use the same ETag for different content.
            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url() + "?channel=other").resolve().dir());
            assertNull(http.ifNoneMatch);
        }
    }

    @Test
    void failedValidatorSaveDoesNotBindOldEtagToNewVersion() throws Exception {
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            downloader(null, http.url()).resolve();
            publish("v2", "new-bytes", null);
            http.etag = "\"v2\"";
            IndexDownloader failing = new IndexDownloader(config(null, http.url())) {
                @Override
                void moveAtomically(Path source, Path target) throws IOException {
                    if (target.equals(cacheDir.resolve("etag"))) {
                        throw new IOException("Validator replacement failed");
                    }
                    super.moveAtomically(source, target);
                }
            };
            assertEquals(cacheDir.resolve("v2"), failing.resolve().dir());
            assertNoPartialFiles();

            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url()).resolve().dir());
            assertNull(http.ifNoneMatch, "A validator for v1 cannot validate the active v2");
            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url()).resolve().dir());
            assertEquals("\"v2\"", http.ifNoneMatch);
            assertEquals(2, http.downloads.get());
        }
    }

    @Test
    void failedFirstActivationDoesNotExposeUnmarkedIndex() throws Exception {
        String url = publish("v1", "index-bytes", null);
        IndexDownloader failing = new IndexDownloader(config(null, url)) {
            @Override
            void moveAtomically(Path source, Path target) throws IOException {
                if (target.equals(cacheDir.resolve("current"))) {
                    throw new AtomicMoveNotSupportedException(source.toString(), target.toString(), "test");
                }
                super.moveAtomically(source, target);
            }
        };
        assertThrows(AtomicMoveNotSupportedException.class, failing::resolve);
        assertFalse(Files.exists(cacheDir.resolve("current")));
        assertFalse(Files.exists(cacheDir.resolve("etag")));
        assertNoPartialFiles();
    }

    @Test
    void metadataHonorsUmaskAndPreservesExistingPermissions() throws Exception {
        assumeTrue(Files.getFileStore(tmp).supportsFileAttributeView("posix"));
        var defaultPermissions = Files.getPosixFilePermissions(Files.createFile(tmp.resolve("ordinary-file")));
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            downloader(null, http.url()).resolve();
            Path marker = cacheDir.resolve("current");
            Path validator = cacheDir.resolve("etag");
            assertEquals(defaultPermissions, Files.getPosixFilePermissions(marker));
            assertEquals(defaultPermissions, Files.getPosixFilePermissions(validator));
            // Preserve both a read-only marker and a group-writable validator despite the process umask.
            var markerPermissions = PosixFilePermissions.fromString("r--r-----");
            var validatorPermissions = PosixFilePermissions.fromString("rw-rw-r--");
            Files.setPosixFilePermissions(marker, markerPermissions);
            Files.setPosixFilePermissions(validator, validatorPermissions);
            publish("v2", "new-bytes", null);
            http.etag = "\"v2\"";

            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url()).resolve().dir());
            assertEquals(markerPermissions, Files.getPosixFilePermissions(marker));
            assertEquals(validatorPermissions, Files.getPosixFilePermissions(validator));
        }
    }

    @Test
    void unavailableUpdateLockStillAllowsCachedReaders() throws Exception {
        String url = publish("v1", "index-bytes", null);
        Path previous = downloader(null, url).resolve().dir();
        Files.deleteIfExists(cacheDir.resolve(".update.lock"));
        Files.createDirectory(cacheDir.resolve(".update.lock"));
        publish("v2", "new-bytes", null);
        assertEquals(previous, downloader(null, url).resolve().dir());
        assertFalse(Files.exists(cacheDir.resolve("v2")));
        assertEquals("v1", Files.readString(cacheDir.resolve("current")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unsolicitedNotModifiedRequiresUsableCache(boolean haveCache) throws Exception {
        publish("v1", "index-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            if (haveCache) {
                downloader(null, http.url()).resolve();
                Files.delete(cacheDir.resolve("etag"));
            }
            http.manifestStatus = 304;
            if (haveCache) {
                assertEquals(cacheDir.resolve("v1"), downloader(null, http.url()).resolve().dir());
            } else {
                IOException failure = assertThrows(IOException.class, () -> downloader(null, http.url()).resolve());
                assertTrue(failure.getCause().getMessage().contains("304 without a matching cached validator"));
                assertFalse(Files.exists(cacheDir.resolve("current")));
            }
            assertNull(http.ifNoneMatch);
            assertEquals(haveCache ? 1 : 0, http.downloads.get());
            assertFalse(Files.exists(cacheDir.resolve("etag")));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad uri.zip", "bad%zz.zip", "http://[broken"})
    void malformedAssetFallsBackAndRetriesUnchangedManifest(String asset) throws Exception {
        publish("v1", "old-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            Path previous = downloader(null, http.url()).resolve().dir();
            String validator = Files.readString(cacheDir.resolve("etag"));
            publish("v2", "new-bytes", null);
            Path manifest = publishDir.resolve("index.json");
            String validManifest = Files.readString(manifest);
            var mapper = new ObjectMapper();
            var invalid = (ObjectNode) mapper.readTree(validManifest);
            invalid.put("asset", asset);
            Files.writeString(manifest, mapper.writeValueAsString(invalid));
            http.etag = "\"v2\"";

            assertEquals(previous, downloader(null, http.url()).resolve().dir());
            assertEquals("v1", Files.readString(cacheDir.resolve("current")));
            assertEquals(validator, Files.readString(cacheDir.resolve("etag")));
            assertEquals("old-bytes", readIndexMarker(previous));
            assertEquals(1, http.downloads.get());
            assertFalse(Files.exists(cacheDir.resolve("v2")));
            assertNoPartialFiles();

            Files.writeString(manifest, validManifest);
            assertEquals(cacheDir.resolve("v2"), downloader(null, http.url()).resolve().dir());
            assertEquals("new-bytes", readIndexMarker(cacheDir.resolve("v2")));
            assertEquals(2, http.downloads.get());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad uri.zip", "bad%zz.zip", "http://[broken"})
    void malformedAssetWithEmptyCacheFailsWithoutStaging(String asset) throws Exception {
        String url = publish("v1", "index-bytes", null);
        var mapper = new ObjectMapper();
        Path manifest = publishDir.resolve("index.json");
        var invalid = (ObjectNode) mapper.readTree(Files.readString(manifest));
        invalid.put("asset", asset);
        Files.writeString(manifest, mapper.writeValueAsString(invalid));

        IOException failure = assertThrows(IOException.class, () -> downloader(null, url).resolve());
        assertTrue(failure.getMessage().contains("Invalid index asset URI"), failure.toString());
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertFalse(Files.exists(cacheDir.resolve("current")));
        assertFalse(Files.exists(cacheDir.resolve("etag")));
        assertFalse(Files.exists(cacheDir.resolve("v1")));
        assertNoPartialFiles();
    }

    @Test
    void successfulHttpResponseWithoutEtagRemovesPreviousValidator() throws Exception {
        publish("v1", "index-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            Path previous = downloader(null, http.url()).resolve().dir();
            assertTrue(Files.exists(cacheDir.resolve("etag")));
            http.etag = null;
            assertEquals(previous, downloader(null, http.url()).resolve().dir());
            assertEquals("\"v1\"", http.ifNoneMatch);
            assertFalse(Files.exists(cacheDir.resolve("etag")));
            assertEquals(previous, downloader(null, http.url()).resolve().dir());
            assertNull(http.ifNoneMatch);
            assertEquals(1, http.downloads.get());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "../outside", "<absolute-outside>", "..\\outside", "C:\\outside", ".", "..", "",
            "current", "CURRENT", "etag", "ETAG", ".update.lock", "v1.part", "v1.PART", "v1.", "v 1",
            "CON", "nul.txt", "COM1", "LPT9.zip", "v1\u0000"})
    void unsafeManifestVersionsCannotTouchCache(String version) throws Exception {
        // Keep the historical-code regression overlay inside this test's temporary directory.
        if (version.equals("<absolute-outside>") || version.equals("C:\\outside") && Path.of(version).isAbsolute()) {
            version = tmp.resolve("absolute-outside").toAbsolutePath().toString();
        }
        publish(version, "index-bytes", null);
        try (HttpFixture http = new HttpFixture()) {
            IOException failure = assertThrows(IOException.class, () -> downloader(null, http.url()).resolve());
            assertTrue(failure.getCause().getMessage().contains("safe directory name"));
            assertEquals(0, http.downloads.get(), "Reject the version before downloading or constructing paths");
            assertFalse(Files.exists(cacheDir.resolve("current")));
            assertNoPartialFiles();
        }
    }

    @Test
    void unsafeUpdateAndCachedMarkerCannotEscapeCache() throws Exception {
        String url = publish("v1", "old-bytes", null);
        Path previous = downloader(null, url).resolve().dir();
        Path outside = Files.createDirectory(tmp.resolve("outside"));
        Path sentinel = Files.writeString(outside.resolve("keep"), "untouched");
        publish("../outside", "new-bytes", null);
        assertEquals(previous, downloader(null, url).resolve().dir());
        assertEquals("v1", Files.readString(cacheDir.resolve("current")));

        Files.writeString(cacheDir.resolve("current"), "../outside");
        assertThrows(IOException.class, () -> downloader(null, url).resolve());
        assertEquals("untouched", Files.readString(sentinel));
        assertFalse(Files.exists(outside.resolve("segments_1")));
    }

    @Test
    void versionSymlinkIsNeitherActivatedNorUsedAsCachedFallback() throws Exception {
        String url = publish("v1", "index-bytes", null);
        Files.createDirectories(cacheDir);
        Path outside = Files.createDirectory(tmp.resolve("outside"));
        Path sentinel = Files.writeString(outside.resolve("keep"), "untouched");
        Files.createSymbolicLink(cacheDir.resolve("v1"), outside);
        assertThrows(IOException.class, () -> downloader(null, url).resolve());
        assertFalse(Files.exists(cacheDir.resolve("current")));

        Files.writeString(cacheDir.resolve("current"), "v1");
        assertThrows(IOException.class, () -> downloader(null, "file://" + tmp.resolve("missing.json")).resolve());
        assertEquals("untouched", Files.readString(sentinel));
    }

    @Test
    void downloadCleansLegacyStagingDirectories() throws Exception {
        String url = publish("v1", "index-bytes", null);
        Path sameVersion = Files.createDirectories(cacheDir.resolve("v1.part"));
        Files.writeString(sameVersion.resolve("segments_1"), "interrupted extraction");
        Path oldVersion = Files.createDirectory(cacheDir.resolve("v0.part"));
        Files.writeString(oldVersion.resolve("segments_1"), "older interrupted extraction");

        assertEquals(cacheDir.resolve("v1"), downloader(null, url).resolve().dir());
        assertNoPartialFiles();
        assertEquals("index-bytes", readIndexMarker(cacheDir.resolve("v1")));
    }

    @Test
    void cachedResolveCleansOnlyRecognizedLegacyStagingDirectories() throws Exception {
        String url = publish("v1", "index-bytes", null);
        Path previous = downloader(null, url).resolve().dir();
        Path oldStage = Files.createDirectory(cacheDir.resolve("v0.part"));
        Files.writeString(oldStage.resolve("segments_1"), "interrupted extraction");
        Path unknownStage = Files.createDirectory(cacheDir.resolve("not a version.part"));
        Path unknown = Files.writeString(unknownStage.resolve("keep"), "unrelated directory");
        Path unrelatedFile = Files.writeString(cacheDir.resolve("notes.part"), "unrelated file");

        assertEquals(previous, downloader(null, url).resolve().dir());
        assertFalse(Files.exists(oldStage));
        assertEquals("unrelated directory", Files.readString(unknown));
        assertEquals("unrelated file", Files.readString(unrelatedFile));
        assertEquals("index-bytes", readIndexMarker(previous));
    }

    @Test
    void legacyStagingSymlinkIsNotFollowedOrRemoved() throws Exception {
        String url = publish("v1", "index-bytes", null);
        Path previous = downloader(null, url).resolve().dir();
        Path outside = Files.createDirectory(tmp.resolve("outside-staging"));
        Path sentinel = Files.writeString(outside.resolve("keep"), "untouched");
        Path link = Files.createSymbolicLink(cacheDir.resolve("v0.part"), outside);

        assertEquals(previous, downloader(null, url).resolve().dir());
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("untouched", Files.readString(sentinel));
    }

    @Test
    void cachedResolveCleansInterruptedStagingFiles() throws Exception {
        String url = publish("v1", "index-bytes", null);
        Path previous = downloader(null, url).resolve().dir();
        String suffix = "-12345678-1234-1234-1234-123456789abc.part";
        Path stage = Files.createDirectory(cacheDir.resolve(".index" + suffix));
        Files.writeString(stage.resolve("segments_1"), "partial extraction");
        Files.writeString(cacheDir.resolve("index-12345678.zip.part"), "partial download");
        Files.writeString(cacheDir.resolve("current" + suffix), "partial marker");
        Files.writeString(cacheDir.resolve("etag" + suffix), "partial validator");
        assertEquals(previous, downloader(null, url).resolve().dir());
        assertNoPartialFiles();
        assertEquals("index-bytes", readIndexMarker(previous));
    }

    @Test
    void failedDirectoryActivationKeepsPreviousCacheAndRetriesDownload() throws Exception {
        String url = publish("v1", "old-bytes", null);
        Path previous = downloader(null, url).resolve().dir();
        publish("v2", "new-bytes", null);
        IndexDownloader failing = new IndexDownloader(config(null, url)) {
            @Override
            void moveAtomically(Path source, Path target) throws IOException {
                if (target.equals(cacheDir.resolve("v2"))) {
                    throw new AtomicMoveNotSupportedException(source.toString(), target.toString(), "test");
                }
                super.moveAtomically(source, target);
            }
        };
        assertEquals(previous, failing.resolve().dir());
        assertEquals("v1", Files.readString(cacheDir.resolve("current")));
        assertFalse(Files.exists(cacheDir.resolve("v2")), "Never leave a partially installed version to reuse");
        assertNoPartialFiles();
        assertEquals(cacheDir.resolve("v2"), downloader(null, url).resolve().dir());
        assertEquals("new-bytes", readIndexMarker(cacheDir.resolve("v2")));
    }

    @ParameterizedTest
    @ValueSource(ints = {128, 129})
    void versionLengthLimitLeavesRoomForFilesystemNames(int length) throws Exception {
        String version = "v".repeat(length);
        String url = publish(version, "index-bytes", null);
        if (length == 128) {
            assertEquals(cacheDir.resolve(version), downloader(null, url).resolve().dir());
        } else {
            assertThrows(IOException.class, () -> downloader(null, url).resolve());
            assertFalse(Files.exists(cacheDir.resolve("current")));
        }
        assertNoPartialFiles();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentResolversSerializeTheWholeUpdate(boolean separateProcesses) throws Exception {
        publish("v1", "index-bytes", null);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        Process firstProcess = null;
        Process secondProcess = null;
        try (HttpFixture http = new HttpFixture()) {
            http.releaseDownload = new CountDownLatch(1);
            Path firstLog = tmp.resolve("first.log");
            Path secondLog = tmp.resolve("second.log");
            var first = separateProcesses ? null : callers.submit(() -> downloader(null, http.url()).resolve());
            if (separateProcesses) {
                firstProcess = startResolverProcess(http.url(), firstLog);
            }
            try {
                assertTrue(http.downloadStarted.await(20, TimeUnit.SECONDS));
                CountDownLatch secondStarted = new CountDownLatch(1);
                var second = separateProcesses ? null : callers.submit(() -> {
                    IndexDownloader resolver = downloader(null, http.url());
                    secondStarted.countDown();
                    return resolver.resolve();
                });
                if (separateProcesses) {
                    secondProcess = startResolverProcess(http.url(), secondLog);
                    Process process = secondProcess;
                    var ready = callers.submit(() -> {
                        try (var output = process.inputReader()) {
                            return output.readLine();
                        }
                    });
                    assertEquals("ready", ready.get(20, TimeUnit.SECONDS));
                } else {
                    assertTrue(secondStarted.await(20, TimeUnit.SECONDS));
                }
                assertFalse(http.secondManifest.await(1, TimeUnit.SECONDS),
                        "The second resolver must wait before reading the manifest and cache state");
                http.releaseDownload.countDown();
                if (separateProcesses) {
                    assertTrue(firstProcess.waitFor(20, TimeUnit.SECONDS));
                    assertTrue(secondProcess.waitFor(20, TimeUnit.SECONDS));
                    assertEquals(0, firstProcess.exitValue(), Files.readString(firstLog));
                    assertEquals(0, secondProcess.exitValue(), Files.readString(secondLog));
                } else {
                    assertEquals(cacheDir.resolve("v1"), first.get(20, TimeUnit.SECONDS).dir());
                    assertEquals(cacheDir.resolve("v1"), second.get(20, TimeUnit.SECONDS).dir());
                }
                assertEquals(1, http.downloads.get());
                // A waiting process can reuse the newly activated cache before its owner releases the lock.
                assertTrue(http.notModified.get() <= 1);
                assertEquals("v1", Files.readString(cacheDir.resolve("current")));
                assertEquals("index-bytes", readIndexMarker(cacheDir.resolve("v1")));
                assertNoPartialFiles();
            } finally {
                http.releaseDownload.countDown();
            }
        } finally {
            if (firstProcess != null) {
                firstProcess.destroyForcibly();
            }
            if (secondProcess != null) {
                secondProcess.destroyForcibly();
            }
            callers.shutdownNow();
        }
    }

    private Process startResolverProcess(String url, Path log) throws IOException {
        return new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                IndexDownloaderTest.class.getName(), cacheDir.toString(), url)
                .redirectError(log.toFile()).start();
    }

    /** Child entry point exercises real OS locking with the same resolver and cache as the parent test. */
    public static void main(String[] args) throws Exception {
        IndexDownloaderTest fixture = new IndexDownloaderTest();
        fixture.cacheDir = Path.of(args[0]);
        IndexDownloader resolver = fixture.downloader(null, args[1]);
        System.out.println("ready");
        resolver.resolve();
    }

    private void assertNoPartialFiles() throws IOException {
        try (var files = Files.list(cacheDir)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().endsWith(".part")));
        }
    }

    private class HttpFixture implements AutoCloseable {
        final HttpServer server;
        final AtomicInteger downloads = new AtomicInteger();
        final AtomicInteger notModified = new AtomicInteger();
        final AtomicInteger manifests = new AtomicInteger();
        final CountDownLatch downloadStarted = new CountDownLatch(1);
        final CountDownLatch secondManifest = new CountDownLatch(1);
        final ExecutorService requests = Executors.newCachedThreadPool();
        volatile CountDownLatch releaseDownload = new CountDownLatch(0);
        volatile String etag = "\"v1\"";
        volatile String ifNoneMatch;
        volatile int manifestStatus = 200;
        volatile int assetStatus = 200;
        volatile boolean corruptArchive;

        HttpFixture() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(requests);
            server.createContext("/", exchange -> {
                try (exchange) {
                    boolean manifest = exchange.getRequestURI().getPath().equals("/index.json");
                    int status = manifest ? manifestStatus : assetStatus;
                    if (manifest) {
                        if (manifests.incrementAndGet() == 2) {
                            secondManifest.countDown();
                        }
                        ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
                        if (etag != null) {
                            exchange.getResponseHeaders().set("ETag", etag);
                        }
                        if (status == 304 || (status == 200 && etag != null && etag.equals(ifNoneMatch))) {
                            notModified.incrementAndGet();
                            exchange.sendResponseHeaders(304, -1);
                            return;
                        }
                    } else {
                        downloads.incrementAndGet();
                        downloadStarted.countDown();
                        try {
                            if (!releaseDownload.await(30, TimeUnit.SECONDS)) {
                                throw new IOException("Timed out waiting for test to release download");
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IOException(e);
                        }
                    }
                    byte[] body = !manifest && corruptArchive
                            ? new byte[]{0}
                            : Files.readAllBytes(publishDir.resolve(manifest ? "index.json" : "knowledge-index.zip"));
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/index.json";
        }

        @Override
        public void close() {
            releaseDownload.countDown();
            server.stop(0);
            requests.shutdownNow();
        }
    }

    /**
     * Regression test for pinned version mismatch (IndexDownloader:299). When a pinned client has cached release A and
     * encounters a fresh manifest declaring version B, it must reject the update with both versions in the error
     * message.
     */
    @Test
    void pinnedVersionMismatchReportsBothVersions() throws Exception {
        // Setup: Publish and cache release A
        String url = publish("v1.0", "release-a-content", null);

        // Create pinned downloader for version v1.0
        IndexDownloader pinnedDownloader = new IndexDownloader(new IndexResolverConfig() {
            @Override
            public Optional<String> path() {
                return Optional.empty();
            }

            @Override
            public Optional<String> url() {
                return Optional.of(url);
            }

            @Override
            public String releasesUrl() {
                return "http://unused.invalid/releases";
            }

            @Override
            public Optional<String> version() {
                return Optional.of("v1.0"); // Pinned to v1.0
            }

            @Override
            public String cacheDir() {
                return cacheDir.toString();
            }

            @Override
            public Optional<String> v2CacheDir() {
                return Optional.empty();
            }

            @Override
            public String collectionId() {
                return "apache-camel";
            }

            @Override
            public boolean allowFallback() {
                return false;
            }
        });

        // First resolve - cache v1.0
        IndexDownloader.ResolvedIndex first = pinnedDownloader.resolve();
        assertEquals("release-a-content", readIndexMarker(first.dir()));

        // Update manifest to declare version v2.0 (contradicts pin)
        Path manifestPath = publishDir.resolve("index.json");
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode manifest = (ObjectNode) mapper.readTree(Files.readString(manifestPath));
        manifest.put("version", "v2.0"); // Manifest now claims v2.0
        Files.writeString(manifestPath, mapper.writeValueAsString(manifest));

        // Second resolve - pinned to v1.0 but manifest declares v2.0
        IOException thrown = assertThrows(IOException.class, pinnedDownloader::resolve);

        // Assert both versions appear in the error message
        String message = thrown.getMessage();
        assertTrue(message.contains("v1.0"),
                "Error must mention pinned version v1.0: " + message);
        assertTrue(message.contains("v2.0"),
                "Error must mention manifest version v2.0: " + message);
        assertTrue(message.toLowerCase().contains("mismatch"),
                "Error must indicate version mismatch: " + message);
    }

    /**
     * Regression test for unpinned cache fallback (IndexDownloader:363-397). When an unpinned client has cached release
     * A and encounters a mislabeled release B (correct checksum but wrong collection ID in the index), it must reject B
     * and keep serving A.
     */
    @Test
    void unpinnedUpdateRejectionKeepsPreviousCache() throws Exception {
        // Setup: Publish and cache release v1 for apache-camel
        String url = publish("v1", "v1-content", null);
        IndexDownloader downloader = downloader(null, url);
        IndexDownloader.ResolvedIndex first = downloader.resolve();
        assertEquals("v1-content", readIndexMarker(first.dir()));
        Path v1Path = first.dir();

        // Create a mislabeled v2: correct checksum but index declares WRONG collection ID
        Path v2Source = tmp.resolve("v2-source");
        createMinimalLuceneIndex(v2Source, "v2-content");

        // Inject collection metadata with WRONG collection ID
        try (org.apache.lucene.store.FSDirectory directory = org.apache.lucene.store.FSDirectory.open(v2Source);
             org.apache.lucene.index.IndexWriter writer = new org.apache.lucene.index.IndexWriter(
                     directory, new org.apache.lucene.index.IndexWriterConfig())) {
            org.apache.lucene.document.Document metaDoc = new org.apache.lucene.document.Document();
            metaDoc.add(new org.apache.lucene.document.StringField(
                    org.apache.camel.kit.knowledge.schema.KnowledgeFields.ID,
                    org.apache.camel.kit.knowledge.schema.KnowledgeFields.INDEX_META_ID,
                    org.apache.lucene.document.Field.Store.YES));
            metaDoc.add(new org.apache.lucene.document.StringField(
                    org.apache.camel.kit.knowledge.schema.KnowledgeFields.COLLECTION_ID,
                    "bar-guides", // WRONG - manifest will claim apache-camel
                    org.apache.lucene.document.Field.Store.YES));
            writer.addDocument(metaDoc);
            writer.commit();
        }

        // Package the mislabeled index
        Path zipFile = publishDir.resolve("knowledge-index.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            try (var files = Files.list(v2Source)) {
                for (Path file : files.filter(p -> !p.getFileName().toString().equals("write.lock")).toList()) {
                    zos.putNextEntry(new ZipEntry("knowledge-index/" + file.getFileName().toString()));
                    Files.copy(file, zos);
                    zos.closeEntry();
                }
            }
        }

        // Update manifest to point to mislabeled v2 (manifest claims apache-camel, index contains bar-guides)
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        String sha256 = HexFormat.of().formatHex(digest.digest(Files.readAllBytes(zipFile)));

        ObjectMapper mapper = new ObjectMapper();
        ObjectNode manifest = mapper.createObjectNode();
        manifest.put("version", "v2");
        manifest.put("asset", "knowledge-index.zip");
        manifest.put("sha256", sha256);
        manifest.put("collectionId", "apache-camel"); // Manifest claims apache-camel
        manifest.put("embeddingModel", "granite-embedding-small-english-r2-q8");
        Files.writeString(publishDir.resolve("index.json"), mapper.writeValueAsString(manifest));

        // Resolve again - should reject mislabeled v2 and keep serving v1
        IndexDownloader.ResolvedIndex second = downloader.resolve();

        // Verify still using v1, not the mislabeled v2
        assertEquals(v1Path, second.dir(), "Must keep serving cached v1 after rejecting mislabeled v2");
        assertEquals("v1-content", readIndexMarker(second.dir()),
                "Content must still be v1, not v2");
        assertEquals("v1", Files.readString(cacheDir.resolve("current")),
                "Current marker must point to v1 (protects offline restart)");
    }

}
