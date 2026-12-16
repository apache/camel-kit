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
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.apache.camel.kit.knowledge.embedding.OnnxEmbeddingProvider;
import org.apache.camel.kit.knowledge.schema.KnowledgeFields;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.FSDirectory;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves the knowledge index from a JSON manifest published as a GitHub Release asset (or any https/file URL).
 * Downloaded versions live in a local cache and are opened in place — no per-startup extraction.
 *
 * <p>
 * Resolution order:
 * <ol>
 * <li>{@code knowledge.index.path} — a local index directory, used directly (dev/tests/air-gapped)</li>
 * <li>Compatible GitHub index release (or explicit {@code knowledge.index.url} manifest) → compare version with the
 * cache's {@code current} marker → download + sha256-verify + unzip + atomic swap only when a new version is available;
 * offline falls back to the cached version</li>
 * </ol>
 * The legacy classpath extraction fallback lives in {@link LuceneSearchService}.
 */
@ApplicationScoped
public class IndexDownloader {

    private static final Logger LOG = LoggerFactory.getLogger(IndexDownloader.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration MANIFEST_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration ASSET_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration LOCK_TIMEOUT = Duration.ofSeconds(5);
    private static final String RELEASE_TIMESTAMP = "([0-9]{4}\\.[0-9]{2}\\.[0-9]{2}-[0-9]{6})";
    // @ cannot occur in a manifest version: the same timestamp may exist in both channels.
    private static final String V2_CACHE_PREFIX = "v2@";
    /** Request headers re-sent on a validated redirect hop; the downloader sets no others. */
    private static final List<String> FORWARDED_REQUEST_HEADERS = List.of("Accept", "If-None-Match");
    private static final int MAX_RELEASE_PAGES = 10;
    private static final int MAX_RELEASE_PAGE_BYTES = 2 * 1024 * 1024;

    // ponytail: one configured cache per server; serialize JVM callers to avoid overlapping file locks.
    private static final ReentrantLock CACHE_LOCK = new ReentrantLock();
    private static final Pattern STAGING_NAME = Pattern.compile(
            "(?:\\.index|current|etag)-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.part"
                                                                + "|index-[0-9]+\\.zip\\.part");

    @ConfigProperty(name = "camel.kit.offline", defaultValue = "false")
    boolean offline;

    private final IndexResolverConfig config;
    private final Duration lockTimeout;
    private final Duration manifestTimeout;
    private final Duration assetTimeout;
    private final ObjectMapper mapper = new ObjectMapper();
    // NEVER, not NORMAL: redirects are followed manually in send() so each hop's transport is validated
    // (requireFetchableUri) before it is fetched. NORMAL would follow a loopback->non-loopback-http hop first.
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    static final class OfflineIndexMissingException extends IOException {
        OfflineIndexMissingException() {
            super("Offline Knowledge index missing. Run a query online or set KNOWLEDGE_INDEX_PATH.");
        }
    }

    /** A resolved index directory; temporary directories are deleted at shutdown. */
    public record ResolvedIndex(Path dir, boolean temporary) {
    }

    record Manifest(String version, String sha256, String asset, int format, String etag, String collectionVersion) {
        String cacheKey() {
            return format == 2 ? V2_CACHE_PREFIX + version : version;
        }
    }

    /**
     * Exception indicating a verified incompatibility between cached index and manifest. Unlike generic IOExceptions
     * (network errors, etc.), this should NOT fallback to cache.
     */
    static class IndexIncompatibilityException extends IOException {
        IndexIncompatibilityException(String message) {
            super(message);
        }
    }

    @Inject
    public IndexDownloader(IndexResolverConfig config) {
        this(config, LOCK_TIMEOUT, MANIFEST_TIMEOUT, ASSET_TIMEOUT);
    }

    IndexDownloader(IndexResolverConfig config, Duration lockTimeout, Duration manifestTimeout, Duration assetTimeout) {
        this.config = config;
        this.lockTimeout = lockTimeout;
        this.manifestTimeout = manifestTimeout;
        this.assetTimeout = assetTimeout;
    }

    /**
     * Validate and normalize collection ID to prevent path traversal attacks. Collection ID must be a safe directory
     * name: ASCII letters, digits, hyphens only.
     */
    private String validateAndNormalizeCollectionId(String collectionId) throws IOException {
        if (collectionId == null || collectionId.isBlank()) {
            throw new IOException("Collection ID cannot be empty");
        }
        String normalized = collectionId.trim();
        // Allow only safe characters: letters, digits, hyphens
        if (!normalized.matches("[a-zA-Z0-9-]+")) {
            throw new IOException(
                    "Invalid collection ID: '" + collectionId + "'. " +
                                  "Must contain only letters, digits, and hyphens.");
        }
        // Prevent reserved names
        if ("current".equals(normalized) || "etag".equals(normalized) || normalized.endsWith(".part")) {
            throw new IOException("Reserved collection ID: " + normalized);
        }
        return normalized;
    }

    public ResolvedIndex resolve() throws IOException {
        if (config.version().isPresent()) {
            validateVersion(config.version().get());
        }
        // 1. Explicit local path — no network, no cache
        if (config.path().isPresent() && !config.path().get().isBlank()) {
            Path path = Path.of(config.path().get()).toAbsolutePath().normalize();
            if (!Files.isDirectory(path)) {
                throw new IOException("knowledge.index.path is not a directory: " + path);
            }
            LOG.info("Using local knowledge index: {}", path);
            return new ResolvedIndex(path, false);
        }

        Path configuredLegacy = Path.of(config.cacheDir()).toAbsolutePath().normalize();
        Path writableRoot = writableCacheRoot(config);
        String collectionId = validateAndNormalizeCollectionId(config.collectionId());
        requireSeparateCaches(configuredLegacy, writableRoot);
        Path legacyDir = collectionCache(configuredLegacy, collectionId);
        Path cacheDir = collectionCache(writableRoot, collectionId);
        if (Files.isSymbolicLink(cacheDir)) {
            throw new IOException("Collection cache directory is a symbolic link: " + cacheDir);
        }
        if (offline) {
            Path cached = availableCache(cacheDir, legacyDir, writableRoot, configuredLegacy);
            if (cached == null) {
                throw new OfflineIndexMissingException();
            }
            return new ResolvedIndex(cached, false);
        }
        boolean locked = false;
        long deadline = System.nanoTime() + lockTimeout.toNanos();
        try {
            Files.createDirectories(cacheDir);
            locked = CACHE_LOCK.tryLock();
            if (!locked && cachedDirectory(cacheDir) == null) {
                locked = CACHE_LOCK.tryLock(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            }
            if (!locked) {
                throw new IOException("Index cache update lock is busy");
            }
            // Keep this file: deleting a lock file would let processes lock different inodes.
            try (FileChannel channel = FileChannel.open(cacheDir.resolve(".update.lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                 FileLock lock = acquireFileLock(channel, cacheDir, deadline)) {
                cleanupStaging(cacheDir);
                return resolveCached(cacheDir);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Index cache update interrupted", e);
        } catch (IndexIncompatibilityException e) {
            // Verified incompatibility - do NOT fallback to cache, propagate error
            throw e;
        } catch (IOException e) {
            Path cachedDir = availableCache(cacheDir, legacyDir, writableRoot, configuredLegacy);
            if (cachedDir != null) {
                LOG.warn("Index update failed ({}); using cached index {}", e.toString(), cachedDir);
                return new ResolvedIndex(cachedDir, false);
            }
            throw e;
        } finally {
            if (locked) {
                CACHE_LOCK.unlock();
            }
        }
    }

    static Path writableCacheRoot(IndexResolverConfig config) {
        Path legacy = Path.of(config.cacheDir()).toAbsolutePath().normalize();
        return config.v2CacheDir().map(Path::of).orElseGet(() -> Path.of(legacy + "-v2")).toAbsolutePath().normalize();
    }

    private static Path collectionsRoot(Path root) {
        return Path.of(root + "-collections");
    }

    private static void requireSeparateCaches(Path legacyRoot, Path writableRoot) throws IOException {
        for (Path old : List.of(legacyRoot, collectionsRoot(legacyRoot))) {
            Path legacy = old.toFile().getCanonicalFile().toPath();
            for (Path next : List.of(writableRoot, collectionsRoot(writableRoot))) {
                Path writable = next.toFile().getCanonicalFile().toPath();
                if (writable.startsWith(legacy) || legacy.startsWith(writable)) {
                    throw new IOException("The Lucene 10 and legacy index caches must be separate directories");
                }
            }
        }
    }

    static Path collectionCache(Path root, String id) throws IOException {
        if ("apache-camel".equals(id)) {
            return root;
        }
        Path parent = collectionsRoot(root);
        Path directory = parent.resolve(id);
        if (Files.isSymbolicLink(parent) || Files.isSymbolicLink(directory)) {
            throw new IOException("Collection cache directory is a symbolic link: " + directory);
        }
        return directory;
    }

    private Path availableCache(Path cacheDir, Path legacyDir, Path writableRoot, Path legacyRoot) {
        Path cached = cachedDirectory(cacheDir, legacyDir);
        if (cached == null && config.allowFallback() && !cacheDir.equals(writableRoot)) {
            cached = cachedDirectory(writableRoot, legacyRoot);
        }
        return cached;
    }

    boolean isOffline() {
        return offline;
    }

    boolean isVersionPinned() {
        return config.version().isPresent();
    }

    private FileLock acquireFileLock(FileChannel channel, Path cacheDir, long deadline)
            throws IOException, InterruptedException {
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            try {
                FileLock lock = channel.tryLock();
                if (lock != null) {
                    return lock;
                }
            } catch (OverlappingFileLockException e) {
                // A caller outside this resolver may hold a lock in this JVM.
            }
            long remaining = deadline - System.nanoTime();
            if (cachedDirectory(cacheDir) != null || remaining <= 0) {
                throw new IOException("Index cache update lock is busy");
            }
            TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(50)));
        }
    }

    private ResolvedIndex resolveCached(Path cacheDir) throws IOException {
        Path marker = cacheDir.resolve("current");
        Path cachedDir = cachedDirectory(cacheDir);
        String cachedVersion = cachedDir != null ? cachedDir.getFileName().toString() : null;
        boolean haveCached = cachedDir != null;

        URI manifestUri;
        Manifest manifest;
        try {
            ManifestLocation location = discoverManifest();
            manifestUri = location.uri();
            manifest = fetchManifest(manifestUri, cacheDir, haveCached ? cachedVersion : null);
            String key = manifest == null ? cachedVersion : manifest.cacheKey();
            String declaredVersion = logicalVersion(key);
            if (location.version() != null && !location.version().equals(declaredVersion)) {
                throw new IndexIncompatibilityException(
                        "Release version mismatch: requested '" + location.version()
                                                        + "' but manifest declares '" + declaredVersion + "'");
            }
            if (location.format() != 0 && location.format() != (key.startsWith(V2_CACHE_PREFIX) ? 2 : 1)) {
                throw new IndexIncompatibilityException("Index manifest format does not match its release tag");
            }
            if (manifest == null) {
                // 304 Not Modified — the cached version is current
                LOG.info("Knowledge index up to date (version {})", cachedVersion);
                return new ResolvedIndex(cachedDir, false);
            }
        } catch (IndexIncompatibilityException e) {
            // For pinned versions, incompatibility is an error (no fallback)
            // For unpinned, treat as a failed update and keep working cache
            if (config.version().isPresent()) {
                throw e; // Pinned: strict requirement, fail
            }
            // Unpinned: treat incompatibility as a failed manifest check
            if (haveCached) {
                LOG.warn("Index manifest incompatibility ({}); using cached version {}", e.getMessage(), cachedVersion);
                return new ResolvedIndex(cachedDir, false);
            }
            throw new IOException(
                    "Cannot resolve index manifest and no matching cached index exists. " + e.getMessage(),
                    e);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (haveCached) {
                LOG.warn("Index manifest check failed ({}); using cached version {}", e.toString(), cachedVersion);
                return new ResolvedIndex(cachedDir, false);
            }
            throw new IOException(
                    "Cannot resolve index manifest and no matching cached index exists in " + cacheDir
                                  + ". Set knowledge.index.path to a local index directory, or knowledge.index.url "
                                  + "to a reachable manifest.",
                    e);
        }

        String key = manifest.cacheKey();
        if (key.equals(cachedVersion)) {
            // Verify the cached version against the fresh manifest before reactivating
            // This catches cases where a pinned version was cached but the manifest changed
            // (e.g., corpus version mismatch, collection ID mismatch)
            LOG.info("Verifying cached version {} against fresh manifest", cachedVersion);
            try {
                verifyStagedIndex(cachedDir, manifest);
            } catch (IndexIncompatibilityException e) {
                // Verified incompatibility - do NOT fallback, propagate
                throw e;
            } catch (IOException e) {
                // Verification failed - treat as incompatibility
                throw new IndexIncompatibilityException(
                        "Cached index version " + cachedVersion + " failed verification against fresh manifest: " +
                                                        e.getMessage()
                                                        + ". The cached snapshot does not match the current manifest declaration. "
                                                        +
                                                        "Delete " + cachedDir + " to force re-download.");
            }
            saveValidator(cacheDir, manifestUri, manifest);
            LOG.info("Knowledge index up to date (version {})", cachedVersion);
            return new ResolvedIndex(cachedDir, false);
        }

        Path versionDir = versionDirectory(cacheDir, key);
        try {
            if (!Files.isDirectory(versionDir)) {
                downloadAndUnpack(manifestUri, manifest, cacheDir, versionDir);
            } else {
                // Verify cached snapshot before reactivating it - must match declared version
                LOG.info("Version {} already cached, verifying before reactivating", manifest.version());
                try {
                    verifyStagedIndex(versionDir, manifest);
                } catch (IOException e) {
                    throw new IndexIncompatibilityException(
                            "Cached index version " + manifest.version() + " failed verification: " + e.getMessage() +
                                                            ". The cached snapshot does not match the declared manifest. "
                                                            +
                                                            "Delete " + versionDir + " to force re-download.");
                }
            }

            writeAtomically(marker, key);
            saveValidator(cacheDir, manifestUri, manifest);
            // Pruning follows activation and the best-effort validator-save attempt.
            prune(cacheDir, key, cachedVersion);
            LOG.info("Knowledge index version {} ready at {}", manifest.version(), versionDir);
            return new ResolvedIndex(versionDir, false);
        } catch (IndexIncompatibilityException e) {
            // Staged or downloaded index is incompatible (collection mismatch, format, model, etc.)
            // For pinned versions, this is an error (strict requirement)
            // For unpinned, treat as a failed update and keep serving the previous verified index
            if (config.version().isPresent()) {
                throw e; // Pinned: strict requirement, fail
            }
            // Unpinned: reject bad update, keep serving previous verified snapshot
            if (haveCached) {
                LOG.warn("Update rejected due to incompatibility ({}); continuing to serve cached version {}",
                        e.getMessage(), cachedVersion);
                return new ResolvedIndex(cachedDir, false);
            }
            // No previous cache to fall back to - propagate error
            throw e;
        }
    }

    private Path cachedDirectory(Path cacheDir, Path legacyDir) {
        Path active = cachedDirectory(cacheDir);
        return active == null ? cachedDirectory(legacyDir) : active;
    }

    private Path cachedDirectory(Path cacheDir) {
        try {
            if (config.version().isPresent()) {
                Path currentFormat = versionDirectory(cacheDir, V2_CACHE_PREFIX + config.version().get());
                if (Files.isDirectory(currentFormat, LinkOption.NOFOLLOW_LINKS)) {
                    return currentFormat;
                }
                Path pinned = versionDirectory(cacheDir, config.version().get());
                return Files.isDirectory(pinned, LinkOption.NOFOLLOW_LINKS) ? pinned : null;
            }
            Path marker = cacheDir.resolve("current");
            if (Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
                Path dir = versionDirectory(cacheDir, Files.readString(marker).trim());
                if (Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                    return dir;
                }
            }
        } catch (IOException e) {
            LOG.warn("Cannot use cached index marker: {}", e.toString());
        }
        return null;
    }

    private record ManifestLocation(URI uri, String version, int format) {
    }

    private ManifestLocation discoverManifest() throws IOException, InterruptedException {
        if (config.url().isPresent()) {
            URI manifestUri = URI.create(config.url().get());
            requireFetchableUri(manifestUri);
            return new ManifestLocation(manifestUri, config.version().orElse(null), 0);
        }
        URI endpoint = URI.create(config.releasesUrl());
        requireFetchableUri(endpoint);
        String id = config.collectionId();
        String qualifier = "apache-camel".equals(id) ? "" : id + "-";
        if (config.version().isPresent()) {
            String version = config.version().get();
            for (int format : List.of(2, 1)) {
                String tag = "knowledge-index-v" + format + "-" + qualifier + version;
                URI pinned = URI.create(endpoint.toString().replaceAll("/+$", "") + "/tags/" + tag);
                ReleasePage page = fetchReleasePage(pinned, true);
                if (page != null) {
                    URI asset = releaseManifest(page.document(), tag)
                            .orElseThrow(() -> new IOException("Pinned index release is unavailable: " + tag));
                    return new ManifestLocation(asset, version, format);
                }
            }
            throw new IOException("Pinned index release is unavailable: " + version);
        }

        URI page = URI.create(endpoint + (endpoint.getQuery() == null ? "?" : "&") + "per_page=100");
        Pattern releaseTag = Pattern.compile("knowledge-index-v([12])-" + Pattern.quote(qualifier) + RELEASE_TIMESTAMP);
        ManifestLocation selected = null;
        for (int count = 0; page != null && count < MAX_RELEASE_PAGES; count++) {
            ReleasePage result = fetchReleasePage(page, false);
            if (!result.document().isArray()) {
                throw new IOException("Expected a GitHub release list");
            }
            for (JsonNode release : result.document()) {
                String tag = release.path("tag_name").asText();
                var match = releaseTag.matcher(tag);
                if (!match.matches()) {
                    continue;
                }
                int format = Integer.parseInt(match.group(1));
                String version = match.group(2);
                Optional<URI> asset = releaseManifest(release, tag);
                if (asset.isPresent() && (selected == null || format > selected.format()
                        || format == selected.format() && version.compareTo(selected.version()) > 0)) {
                    selected = new ManifestLocation(asset.get(), version, format);
                }
            }
            page = result.next();
            if (page != null && (!endpoint.getScheme().equals(page.getScheme())
                    || !java.util.Objects.equals(endpoint.getAuthority(), page.getAuthority())
                    || !endpoint.getPath().equals(page.getPath()))) {
                throw new IOException("Release pagination changed the configured endpoint");
            }
        }
        if (page != null) {
            throw new IOException("Index discovery exceeded the release-page limit; configure knowledge.index.url");
        }
        if (selected == null) {
            throw new IOException("No published compatible index release found at " + endpoint);
        }
        return selected;
    }

    private Optional<URI> releaseManifest(JsonNode release, String tag) throws IOException {
        if (release.path("draft").asBoolean() || release.path("prerelease").asBoolean()
                || !tag.equals(release.path("tag_name").asText())) {
            return Optional.empty();
        }
        for (JsonNode asset : release.path("assets")) {
            if ("index.json".equals(asset.path("name").asText())) {
                try {
                    URI uri = URI.create(asset.path("browser_download_url").asText());
                    requireFetchableUri(uri);
                    return Optional.of(uri);
                } catch (IllegalArgumentException e) {
                    throw new IOException("Invalid index manifest download URL", e);
                }
            }
        }
        return Optional.empty();
    }

    private record ReleasePage(JsonNode document, URI next) {
    }

    private ReleasePage fetchReleasePage(URI uri, boolean allowNotFound) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(manifestTimeout)
                .header("Accept", "application/vnd.github+json").GET().build();
        HttpResponse<InputStream> response = send(request);
        try (InputStream in = response.body()) {
            if (allowNotFound && response.statusCode() == 404) {
                return null;
            }
            if (response.statusCode() != 200) {
                throw new IOException("Index discovery returned HTTP " + response.statusCode());
            }
            byte[] bytes = in.readNBytes(MAX_RELEASE_PAGE_BYTES + 1);
            if (bytes.length > MAX_RELEASE_PAGE_BYTES) {
                throw new IOException("Index release page is too large");
            }
            var link = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"")
                    .matcher(response.headers().firstValue("Link").orElse(""));
            return new ReleasePage(mapper.readTree(bytes), link.find() ? URI.create(link.group(1)) : null);
        }
    }

    private static void validateVersion(String version) throws IOException {
        String lower = version.toLowerCase(Locale.ROOT);
        if (!version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}") || version.endsWith(".")
                || lower.endsWith(".part") || lower.equals("current") || lower.equals("etag")
                || lower.matches("(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?")) {
            throw new IOException("Index version must be a safe directory name: " + version);
        }
    }

    /**
     * The manifest carries the sha256 that verifies the archive, so fetching the manifest (or the asset) over cleartext
     * would let a man-in-the-middle rewrite both the content and its expected hash. Allow {@code https} and local
     * {@code file} URIs anywhere; allow {@code http} only to a loopback host, which has no network attacker and keeps
     * local testing working.
     */
    private static void requireFetchableUri(URI uri) throws IOException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        switch (scheme) {
            case "https", "file" -> {
            }
            case "http" -> {
                if (!isLoopbackHost(uri.getHost())) {
                    throw new IOException(
                            "Refusing to fetch the knowledge index over cleartext http from a non-loopback host; "
                                          + "use https, since the manifest's sha256 cannot protect a manifest served over http: "
                                          + uri);
                }
            }
            default -> throw new IOException("Unsupported index URI scheme (expected https or file): " + uri);
        }
    }

    private static boolean isLoopbackHost(String host) {
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("localhost") || h.equals("::1") || h.equals("[::1]") || h.matches("127(\\.\\d{1,3}){3}");
    }

    private static String logicalVersion(String key) {
        return key.startsWith(V2_CACHE_PREFIX) ? key.substring(V2_CACHE_PREFIX.length()) : key;
    }

    private static Path versionDirectory(Path cacheDir, String version) throws IOException {
        validateVersion(logicalVersion(version));
        Path dir = cacheDir.resolve(version);
        if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Index version path is not a real directory: " + dir);
        }
        return dir;
    }

    /** Fetches and parses the manifest. Returns null on HTTP 304 (only sent when an ETag is cached). */
    private Manifest fetchManifest(URI uri, Path cacheDir, String cachedVersion)
            throws IOException, InterruptedException {
        byte[] body;
        String etag = null;
        if ("file".equals(uri.getScheme())) {
            body = Files.readAllBytes(Path.of(uri));
        } else {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(manifestTimeout).GET();
            String cachedEtag = readValidator(cacheDir, uri, cachedVersion);
            if (cachedEtag != null) {
                request.header("If-None-Match", cachedEtag);
            }
            HttpResponse<InputStream> response = send(request.build());
            try (InputStream in = response.body()) {
                if (response.statusCode() == 304) {
                    if (cachedEtag == null) {
                        throw new IOException("Manifest returned HTTP 304 without a matching cached validator");
                    }
                    return null;
                }
                if (response.statusCode() != 200) {
                    throw new IOException("Manifest fetch returned HTTP " + response.statusCode());
                }
                etag = response.headers().firstValue("ETag").orElse(null);
                body = in.readAllBytes();
            }
        }

        JsonNode root = mapper.readTree(new String(body, StandardCharsets.UTF_8));
        String version = root.path("version").asText(null);
        String sha256 = root.path("sha256").asText(null);
        if (version == null || sha256 == null) {
            throw new IOException("Manifest is missing required fields (version, sha256)");
        }
        validateVersion(version);
        // Legacy manifests omitted format/dimensions; the fixed model ID identifies their v1 contract.
        JsonNode format = root.get("formatVersion");
        JsonNode dimensions = root.get("embeddingDimensions");
        int channel = format == null ? 1 : format.asInt(-1);
        boolean validFormat = format == null || format.isIntegralNumber() && format.canConvertToInt()
                && (channel == 1 || channel == 2);
        boolean validDimensions = dimensions == null
                ? channel == 1
                : dimensions.isIntegralNumber() && dimensions.canConvertToInt()
                        && dimensions.intValue() == OnnxEmbeddingProvider.DIMENSIONS;
        if (!validFormat || !validDimensions
                || !OnnxEmbeddingProvider.MODEL_ID.equals(root.path("embeddingModel").asText())) {
            throw new IndexIncompatibilityException("Index format or embedding model is incompatible with this server");
        }
        // Read collection metadata from manifest (backward compat: apache-camel if omitted)
        String manifestCollectionId = root.path("collectionId").asText(null);
        if (manifestCollectionId == null) {
            manifestCollectionId = "apache-camel";
        }

        // Verify manifest's declared collection matches the requested collection
        String requestedCollection = config.collectionId();
        if (!manifestCollectionId.equals(requestedCollection)) {
            throw new IndexIncompatibilityException(
                    String.format(Locale.ROOT,
                            "Collection mismatch in manifest: requested '%s' but manifest declares '%s'. " +
                                               "Ensure knowledge.index.collection-id matches the published collection.",
                            requestedCollection, manifestCollectionId));
        }

        // Read optional collectionVersion from manifest (for corpus version validation)
        String collectionVersion = root.path("collectionVersion").asText(null);
        return new Manifest(
                version, sha256, root.path("asset").asText("knowledge-index.zip"), channel, etag,
                collectionVersion);
    }

    private String readValidator(Path cacheDir, URI uri, String cachedVersion) {
        if (cachedVersion == null) {
            return null;
        }
        try {
            JsonNode validator = mapper.readTree(Files.readString(cacheDir.resolve("etag")));
            if (validator != null && uri.toString().equals(validator.path("url").asText())
                    && cachedVersion.equals(validator.path("version").asText())) {
                String etag = validator.path("etag").asText(null);
                return etag != null && !etag.isBlank() ? etag : null;
            }
        } catch (IOException e) {
            // Missing or malformed JSON is not a usable validator.
        }
        // Valid JSON scalars (including strong legacy ETags) and mismatched bindings also require a fresh check.
        return null;
    }

    private void saveValidator(Path cacheDir, URI uri, Manifest manifest) {
        try {
            if (manifest.etag() == null) {
                Files.deleteIfExists(cacheDir.resolve("etag"));
            } else {
                String validator = mapper.createObjectNode()
                        .put("url", uri.toString())
                        .put("version", manifest.cacheKey())
                        .put("etag", manifest.etag()).toString();
                writeAtomically(cacheDir.resolve("etag"), validator);
            }
        } catch (IOException e) {
            LOG.warn("Cannot save index manifest validator: {}", e.toString());
        }
    }

    private void writeAtomically(Path target, String content) throws IOException {
        Set<PosixFilePermission> permissions = null;
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            PosixFileAttributeView view = Files.getFileAttributeView(target, PosixFileAttributeView.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (view != null) {
                permissions = view.readAttributes().permissions();
            }
        }
        // A regular new file honors the process umask; createTempFile would restrict POSIX readers to the owner.
        Path pending
                = Files.createFile(target.resolveSibling(target.getFileName() + "-" + UUID.randomUUID() + ".part"));
        try {
            Files.writeString(pending, content);
            // Creation applies umask; preserve explicitly configured permissions on an existing metadata file.
            if (permissions != null) {
                Files.setPosixFilePermissions(pending, permissions);
            }
            moveAtomically(pending, target);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    // Kept separate to inject a failed filesystem replacement in recovery tests.
    void moveAtomically(Path source, Path target) throws IOException {
        // Metadata must never disappear or truncate; a version directory must never be installed partially.
        // Plain moves do not guarantee either invariant, so activation requires atomic filesystem moves.
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Verify that a staged index contains the expected collection metadata before activating it. Opens the index, reads
     * collection metadata, checks it matches configuration and manifest, then closes. This prevents mislabeled releases
     * from displacing working snapshots.
     *
     * @param indexDir The directory containing the extracted Lucene index files (unzip strips the archive prefix)
     * @param manifest The manifest that declared this index version
     */
    private void verifyStagedIndex(Path indexDir, Manifest manifest) throws IOException {
        // unzip extracts files directly to indexDir, not to a subdirectory
        try (FSDirectory directory = FSDirectory.open(indexDir);
             DirectoryReader reader = DirectoryReader.open(directory)) {

            IndexSearcher searcher = new IndexSearcher(reader);

            // Read collection metadata from the staged index
            TopDocs td = searcher.search(
                    new TermQuery(new Term(KnowledgeFields.ID, KnowledgeFields.INDEX_META_ID)), 1);

            String indexCollectionId = null;
            String indexCollectionVersion = null;
            if (td.scoreDocs.length > 0) {
                Document metaDoc = searcher.storedFields().document(td.scoreDocs[0].doc);
                indexCollectionId = metaDoc.get(KnowledgeFields.COLLECTION_ID);
                indexCollectionVersion = metaDoc.get(KnowledgeFields.COLLECTION_VERSION);
            }

            // Backward compatibility: indexes without collection metadata are treated as apache-camel
            if (indexCollectionId == null) {
                indexCollectionId = "apache-camel";
            }

            // Verify the staged index matches the requested collection
            String requestedCollection = config.collectionId();
            if (!indexCollectionId.equals(requestedCollection)) {
                throw new IndexIncompatibilityException(
                        String.format(Locale.ROOT,
                                "Collection mismatch in staged index: requested '%s' but index contains '%s'. " +
                                                   "The downloaded release is mislabeled or intended for a different collection.",
                                requestedCollection, indexCollectionId));
            }

            // Verify the embedded corpus version matches the manifest's declared version
            // manifest.collectionVersion() is what was declared in the release manifest
            // indexCollectionVersion is what's actually embedded in the index
            if (manifest.collectionVersion() != null) {
                // Manifest declares a corpus version - enforce strict matching
                if (indexCollectionVersion == null) {
                    throw new IndexIncompatibilityException(
                            String.format(Locale.ROOT,
                                    "Manifest declares corpus version '%s' but index has no embedded version. " +
                                                       "The index may be from an older build that didn't stamp corpus versions.",
                                    manifest.collectionVersion()));
                }
                if (!indexCollectionVersion.equals(manifest.collectionVersion())) {
                    throw new IndexIncompatibilityException(
                            String.format(Locale.ROOT,
                                    "Corpus version mismatch: manifest declares '%s' but index contains '%s'. " +
                                                       "The downloaded release archive does not match its declared version. "
                                                       +
                                                       "This can happen if the wrong archive was uploaded to the release.",
                                    manifest.collectionVersion(), indexCollectionVersion));
                }
            } else {
                // Legacy manifest without collectionVersion (apache-camel before this feature)
                // Just log what we found in the index
                LOG.info("Legacy manifest (no declared corpus version), index contains version '{}'",
                        indexCollectionVersion != null ? indexCollectionVersion : "unversioned");
            }

            LOG.info("Staged index verified: collection '{}' corpus version '{}' matches manifest",
                    indexCollectionId, indexCollectionVersion != null ? indexCollectionVersion : "unversioned");
        }
    }

    private void downloadAndUnpack(URI manifestUri, Manifest manifest, Path cacheDir, Path versionDir)
            throws IOException {
        final URI assetUri;
        try {
            assetUri = manifestUri.resolve(manifest.asset());
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid index asset URI: " + manifest.asset(), e);
        }
        requireFetchableUri(assetUri);
        LOG.info("Downloading knowledge index {} from {} ...", manifest.version(), assetUri);

        Path zipFile = Files.createTempFile(cacheDir, "index-", ".zip.part");
        Path partDir = cacheDir.resolve(".index-" + UUID.randomUUID() + ".part");
        boolean partCreated = false;
        try {
            String actualSha = downloadTo(assetUri, zipFile);
            if (!actualSha.equalsIgnoreCase(manifest.sha256())) {
                throw new IOException(
                        "Index archive sha256 mismatch: expected " + manifest.sha256()
                                      + " but downloaded " + actualSha);
            }

            Files.createDirectory(partDir);
            partCreated = true;
            unzip(zipFile, partDir);

            // Verify collection metadata in staged index before activation
            verifyStagedIndex(partDir, manifest);

            // Only move to active location after successful validation
            moveAtomically(partDir, versionDir);
        } finally {
            Files.deleteIfExists(zipFile);
            if (partCreated) {
                deleteRecursively(partDir);
            }
        }
    }

    /** Downloads the asset to the target file, returning its sha256 hex. */
    private String downloadTo(URI uri, Path target) throws IOException {
        try (InputStream in = openStream(uri)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var out = Files.newOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    digest.update(buffer, 0, read);
                    out.write(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Index download interrupted from " + uri, e);
        } catch (Exception e) {
            throw new IOException("Index download failed from " + uri, e);
        }
    }

    private InputStream openStream(URI uri) throws IOException, InterruptedException {
        if ("file".equals(uri.getScheme())) {
            return Files.newInputStream(Path.of(uri));
        }
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(assetTimeout).GET().build();
        HttpResponse<InputStream> response = send(request);
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("Index download returned HTTP " + response.statusCode() + " for " + uri);
        }
        return response.body();
    }

    private HttpResponse<InputStream> send(HttpRequest request) throws IOException, InterruptedException {
        final int maxRedirects = 5;
        long deadline = System.nanoTime() + request.timeout().orElseThrow().toNanos();
        HttpRequest current = request;
        for (int hop = 0;; hop++) {
            HttpResponse<InputStream> response = httpClient.send(current, info -> HttpResponse.BodySubscribers.mapping(
                    HttpResponse.BodySubscribers.ofPublisher(), publisher -> new TimedBody(publisher, deadline)));
            int status = response.statusCode();
            if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                return response;
            }
            // Validate the redirect target's transport BEFORE following it; a 304 is not a redirect and
            // is returned above for the conditional-manifest path.
            String target = response.headers().firstValue("Location").orElse(null);
            response.body().close();
            if (hop >= maxRedirects) {
                throw new IOException("Too many index redirects starting from " + request.uri());
            }
            if (target == null) {
                throw new IOException("Index redirect without a Location header from " + current.uri());
            }
            URI next;
            try {
                next = current.uri().resolve(target);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid index redirect target: " + target, e);
            }
            requireFetchableUri(next);
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new HttpTimeoutException("Index redirect handling timed out from " + request.uri());
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(next).timeout(Duration.ofNanos(remaining)).GET();
            // Carry only the request headers this downloader sets: content negotiation and the manifest validator,
            // so a redirected manifest still revalidates with If-None-Match. Nothing else crosses a hop.
            for (String name : FORWARDED_REQUEST_HEADERS) {
                current.headers().firstValue(name).ifPresent(value -> builder.header(name, value));
            }
            current = builder.build();
        }
    }

    /** Bounded HTTP buffering; only the resolving thread reads or writes index files. */
    private static final class TimedBody extends InputStream implements Flow.Subscriber<List<ByteBuffer>> {
        private static final List<ByteBuffer> END = List.of(ByteBuffer.allocate(0));
        private final ArrayBlockingQueue<List<ByteBuffer>> buffers = new ArrayBlockingQueue<>(2);
        private final long deadline;
        private Iterator<ByteBuffer> current = List.<ByteBuffer>of().iterator();
        private ByteBuffer buffer = ByteBuffer.allocate(0);
        private Flow.Subscription subscription;
        private volatile Throwable failure;
        private boolean closed;
        private boolean requestNext;
        private boolean ended;

        TimedBody(Flow.Publisher<List<ByteBuffer>> publisher, long deadline) {
            this.deadline = deadline;
            publisher.subscribe(this);
        }

        @Override
        public synchronized void onSubscribe(Flow.Subscription next) {
            if (closed) {
                next.cancel();
            } else {
                subscription = next;
                next.request(1);
            }
        }

        @Override
        public void onNext(List<ByteBuffer> item) {
            buffers.add(item);
        }

        @Override
        public void onError(Throwable error) {
            failure = error;
            buffers.add(END);
        }

        @Override
        public void onComplete() {
            buffers.add(END);
        }

        @Override
        public int read() throws IOException {
            byte[] single = new byte[1];
            return read(single, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(single[0]);
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, bytes.length);
            if (length == 0) {
                return 0;
            }
            while (true) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new IOException("Index HTTP response interrupted");
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new HttpTimeoutException("Index HTTP response body timed out");
                }
                if (buffer.hasRemaining()) {
                    int count = Math.min(length, buffer.remaining());
                    buffer.get(bytes, offset, count);
                    return count;
                }
                if (current.hasNext()) {
                    buffer = current.next();
                } else if (ended) {
                    return -1;
                } else {
                    if (requestNext) {
                        subscription.request(1);
                    }
                    final List<ByteBuffer> next;
                    try {
                        next = buffers.poll(remaining, TimeUnit.NANOSECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Index HTTP response interrupted", e);
                    }
                    if (next == null) {
                        throw new HttpTimeoutException("Index HTTP response body timed out");
                    }
                    if (next == END) {
                        if (failure != null) {
                            throw new IOException("Index HTTP response failed", failure);
                        }
                        ended = true;
                    } else {
                        current = next.iterator();
                        requestNext = true;
                    }
                }
            }
        }

        @Override
        public synchronized void close() {
            closed = true;
            if (subscription != null) {
                subscription.cancel();
            }
        }
    }

    /** Unzips, stripping the single top-level directory the archive is rooted at (e.g. "knowledge-index-v2/"). */
    private void unzip(Path zipFile, Path targetDir) throws IOException {
        Files.createDirectories(targetDir);
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                int slash = name.indexOf('/');
                if (slash >= 0) {
                    name = name.substring(slash + 1);
                }
                if (name.isEmpty()) {
                    continue;
                }
                Path target = targetDir.resolve(name).normalize();
                if (!target.startsWith(targetDir)) {
                    continue; // zip-slip guard
                }
                Files.createDirectories(target.getParent());
                Files.copy(zis, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** Called only while holding the update lock, so matching staging files belong to interrupted attempts. */
    private void cleanupStaging(Path cacheDir) {
        try (var entries = Files.list(cacheDir)) {
            entries.filter(IndexDownloader::isStaging)
                    .forEach(IndexDownloader::deleteRecursively);
        } catch (IOException e) {
            LOG.warn("Cannot clean interrupted index downloads: {}", e.toString());
        }
    }

    private static boolean isStaging(Path path) {
        String name = path.getFileName().toString();
        if (STAGING_NAME.matcher(name).matches()) {
            return true;
        }
        if (name.endsWith(".part") && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try {
                validateVersion(name.substring(0, name.length() - ".part".length()));
                return true;
            } catch (IOException e) {
                // Unknown directories and symlinks are not abandoned legacy downloads.
            }
        }
        return false;
    }

    /** Keeps the current and previous versions; deletes anything older. */
    private void prune(Path cacheDir, String currentVersion, String previousVersion) {
        try (var entries = Files.list(cacheDir)) {
            entries.filter(Files::isDirectory)
                    .filter(dir -> {
                        String name = dir.getFileName().toString();
                        return !name.equals(currentVersion) && !name.equals(previousVersion)
                                && !name.endsWith(".part");
                    })
                    .forEach(IndexDownloader::deleteRecursively);
        } catch (IOException e) {
            // best-effort cleanup
        }
    }

    private static void deleteRecursively(Path dir) {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
