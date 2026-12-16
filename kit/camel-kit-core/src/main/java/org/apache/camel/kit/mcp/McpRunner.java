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
package org.apache.camel.kit.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarFile;

import javax.xml.parsers.DocumentBuilderFactory;

/** Also shipped as a standalone JDK source file for agent hosts. Keep dependencies in the JDK. */
public final class McpRunner {
    private McpRunner() {
    }

    public static Path cache() {
        return Path.of(System.getProperty("user.home"), ".camel-kit", "mcp-runners");
    }

    private static boolean offline() {
        return Boolean.getBoolean("camel.kit.offline") || "true".equalsIgnoreCase(System.getenv("CAMEL_KIT_OFFLINE"));
    }

    public static void main(String[] args) {
        try {
            if (args.length != 3 || !args[0].equals("--repos")) {
                throw new IOException("Expected --repos <named repositories> <group:artifact:version:runner>");
            }
            Path jar = resolve(cache(), args[1], args[2]);
            var command = new ArrayList<String>();
            command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            forwardProperties(command, "camel.catalog.repos", "quarkus.log.level", "quarkus.http.port");
            if (offline() && args[2].split(":")[1].equals("camel-kit-knowledge-mcp")) {
                try (JarFile runner = new JarFile(jar.toFile())) {
                    if (Boolean.parseBoolean(
                            runner.getManifest().getMainAttributes().getValue("Camel-Kit-Offline-Index"))) {
                        command.add("-Dcamel.kit.offline=true");
                        forwardProperties(command, "user.home", "knowledge.index.path", "knowledge.index.version",
                                "knowledge.index.cache-dir", "knowledge.index.v2-cache-dir");
                    } else {
                        command.add("-Dknowledge.index.path=" + offlineKnowledgeIndex());
                    }
                }
            }
            command.add("-jar");
            command.add(jar.toString());
            Process child = new ProcessBuilder(command).inheritIO().start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                child.destroy();
                try {
                    if (!child.waitFor(3, java.util.concurrent.TimeUnit.SECONDS))
                        child.destroyForcibly();
                } catch (InterruptedException e) {
                    child.destroyForcibly();
                    Thread.currentThread().interrupt();
                }
            }));
            System.exit(child.waitFor());
        } catch (Exception e) {
            System.err.println("Camel Kit MCP: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void forwardProperties(List<String> command, String... properties) {
        for (String property : properties) {
            String value = System.getProperty(property);
            if (value != null) {
                command.add("-D" + property + "=" + value);
            }
        }
    }

    static Path resolve(Path cache, String repos, String coordinate) throws Exception {
        String[] gav = coordinate.split(":", -1);
        Path dir = cacheDirectory(cache, repos, coordinate);
        Files.createDirectories(dir);
        Path jar = dir.resolve(gav[1] + "-" + gav[2] + "-runner.jar");
        Path receipt = dir.resolve("origin.properties");
        try (var channel
                = FileChannel.open(dir.resolve("download.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            if (validReceipt(dir, repos, coordinate)) {
                return jar;
            }
            if (offline()) {
                throw new IOException(
                        "Offline runner cache miss for " + coordinate + ". Start the server once online to populate "
                                      + dir);
            }
            HttpClient client = httpClient();
            String path = gav[0].replace('.', '/') + "/" + gav[1] + "/" + gav[2] + "/";
            for (String repo : repos.split(",", -1)) {
                String location = repo.substring(repo.indexOf('=') + 1).strip();
                URI base = URI.create(location.endsWith("/") ? location : location + "/");
                boolean local = "file".equals(base.getScheme());
                if (!local && (!"https".equals(base.getScheme()) || base.getHost() == null
                        || base.getUserInfo() != null)) {
                    throw new IOException("Expected an HTTPS or local file Maven repository");
                }
                URI folder = base.resolve(path);
                String version = gav[2];
                if (version.endsWith("-SNAPSHOT")) {
                    version = snapshot(client, folder, version);
                    if (version == null && local)
                        version = gav[2];
                    if (version == null)
                        continue;
                }
                URI uri = folder.resolve(gav[1] + "-" + version + "-runner.jar");
                Path tmp = dir.resolve("runner.part");
                Path meta = dir.resolve("origin.part");
                try {
                    try (InputStream in = open(client, uri)) {
                        if (in == null)
                            continue;
                        Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                    }
                    String sha256 = digest(tmp, "SHA-256");
                    String sha = sidecar(client, uri, ".sha256");
                    if (sha != null
                            ? !sha256.equalsIgnoreCase(sha)
                            : !digest(tmp, "SHA-1").equalsIgnoreCase(sidecar(client, uri, ".sha1"))) {
                        throw new IOException("Repository checksum mismatch or missing for " + uri);
                    }
                    try (JarFile archive = new JarFile(tmp.toFile())) {
                        if (archive.getManifest() == null
                                || archive.getManifest().getMainAttributes().getValue("Main-Class") == null)
                            throw new IOException("Artifact is not an executable runner: " + coordinate);
                        if (gav[1].equals("citrus-mcp-server")) {
                            var manifest = archive.getManifest().getMainAttributes();
                            if (!gav[1].equals(manifest.getValue("Implementation-Title"))
                                    || !gav[2].equals(manifest.getValue("Implementation-Version"))) {
                                throw new IOException("Citrus runner manifest does not match " + coordinate);
                            }
                        }
                    }
                    Properties saved = new Properties();
                    saved.setProperty("coordinate", coordinate);
                    saved.setProperty("repositories", repos);
                    saved.setProperty("origin", uri.toString());
                    saved.setProperty("sha256", sha256);
                    try (var out = Files.newOutputStream(meta)) {
                        saved.store(out, "Camel Kit runner");
                    }
                    Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(meta, receipt, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    return jar;
                } finally {
                    Files.deleteIfExists(tmp);
                    Files.deleteIfExists(meta);
                }
            }
            throw new IOException("Runner " + coordinate + " was not found in " + repos);
        }
    }

    static HttpClient httpClient() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .proxy(java.net.ProxySelector.getDefault()).build();
    }

    private static Path offlineKnowledgeIndex() throws IOException {
        String explicit = System.getProperty("knowledge.index.path", System.getenv("KNOWLEDGE_INDEX_PATH"));
        Path index;
        if (explicit != null && !explicit.isBlank()) {
            index = Path.of(explicit);
        } else {
            String configured
                    = System.getProperty("knowledge.index.cache-dir", System.getenv("KNOWLEDGE_INDEX_CACHE_DIR"));
            Path root = configured == null ? cache().resolveSibling("knowledge-index") : Path.of(configured);
            Path marker = root.resolve("current");
            String current = Files.isRegularFile(marker) ? Files.readString(marker).strip() : "";
            if (!current.matches("[a-zA-Z0-9_-]+([.][a-zA-Z0-9_-]+)*")) {
                throw new IOException(
                        "Offline Knowledge index missing in " + root
                                      + ". Run a Knowledge query online or set KNOWLEDGE_INDEX_PATH to a local Lucene index.");
            }
            index = root.resolve(current);
        }
        if (Files.isDirectory(index)) {
            try (var files = Files.newDirectoryStream(index, "segments_*")) {
                if (files.iterator().hasNext())
                    return index.toAbsolutePath();
            }
        }
        throw new IOException("No Lucene segments in offline Knowledge index " + index);
    }

    public static Path cacheDirectory(Path cache, String repos, String coordinate)
            throws IOException, NoSuchAlgorithmException {
        String[] gav = coordinate.split(":", -1);
        if (gav.length != 4 || !gav[0].matches("[a-zA-Z0-9_-]+(\\.[a-zA-Z0-9_-]+)*")
                || !gav[1].matches("[a-zA-Z0-9_-]+") || !gav[2].matches("[0-9]+([.-][a-zA-Z0-9_]+)*")
                || !gav[3].equals("runner"))
            throw new IOException("Invalid runner coordinate " + coordinate);
        String identity = repos + "\n" + coordinate;
        return cache.resolve(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(identity.getBytes(StandardCharsets.UTF_8))));
    }

    public static boolean validReceipt(Path dir, String repos, String coordinate)
            throws IOException, NoSuchAlgorithmException {
        Path receipt = dir.resolve("origin.properties");
        if (!Files.isRegularFile(receipt))
            return false;
        Properties saved = new Properties();
        try (var in = Files.newInputStream(receipt)) {
            saved.load(in);
        }
        String[] gav = coordinate.split(":");
        Path jar = dir.resolve(gav[1] + "-" + gav[2] + "-runner.jar");
        if (coordinate.equals(saved.getProperty("coordinate")) && repos.equals(saved.getProperty("repositories"))
                && Files.isRegularFile(jar) && digest(jar, "SHA-256").equals(saved.getProperty("sha256")))
            return true;
        throw new IOException(
                "Runner cache integrity check failed for " + coordinate + ". Remove " + dir + " and retry online.");
    }

    private static String snapshot(HttpClient client, URI folder, String version) throws Exception {
        try (InputStream in = open(client, folder.resolve("maven-metadata.xml"))) {
            if (in == null)
                return null;
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var entries = factory.newDocumentBuilder().parse(in).getElementsByTagName("snapshotVersion");
            for (int i = 0; i < entries.getLength(); i++) {
                var entry = (org.w3c.dom.Element) entries.item(i);
                if (entry.getElementsByTagName("classifier").getLength() == 0)
                    continue;
                if ("runner".equals(entry.getElementsByTagName("classifier").item(0).getTextContent())
                        && "jar".equals(entry.getElementsByTagName("extension").item(0).getTextContent())) {
                    String value = entry.getElementsByTagName("value").item(0).getTextContent();
                    if (!value.matches(java.util.regex.Pattern.quote(version.substring(0, version.length() - 8))
                                       + "-[0-9]{8}\\.[0-9]{6}-[0-9]+"))
                        throw new IOException("Invalid snapshot version");
                    return value;
                }
            }
            return null;
        }
    }

    private static InputStream open(HttpClient client, URI uri) throws Exception {
        if ("file".equals(uri.getScheme())) {
            try {
                return Files.newInputStream(Path.of(uri));
            } catch (NoSuchFileException e) {
                return null;
            }
        }
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5)).GET().build();
        HttpResponse<InputStream> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw new IOException(
                    "Cannot fetch " + uri + " (" + e.getClass().getSimpleName()
                                  + "). Check the repository and JVM proxy settings.",
                    e);
        }
        if (response.statusCode() == 200)
            return response.body();
        response.body().close();
        if (response.statusCode() == 404)
            return null;
        throw new IOException("HTTP " + response.statusCode() + " for " + uri);
    }

    private static String sidecar(HttpClient client, URI jar, String suffix) throws Exception {
        try (InputStream in = open(client, URI.create(jar + suffix))) {
            return in == null
                    ? null : new String(in.readNBytes(1024), StandardCharsets.US_ASCII).strip().split("\\s+")[0];
        }
    }

    private static String digest(Path file, String algorithm) throws IOException, NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance(algorithm);
        try (var in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
