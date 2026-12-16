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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class McpRunnerTest {
    private static final String GAV = "test.group:fixture:1.0:runner";
    @TempDir
    Path root;

    public static class Fixture {
        public static void main(String[] args) {
            if (Boolean.getBoolean("camel.kit.offline")) {
                System.out.println("offline runner at " + System.getProperty("user.home"));
            } else {
                System.out.println(System.getProperty("knowledge.index.path", "runner-output"));
            }
            System.exit(17);
        }
    }

    public static class ProxyProbe {
        public static void main(String[] args) {
            var proxy = McpRunner.httpClient().proxy().orElseThrow()
                    .select(java.net.URI.create("https://repo.invalid/artifacts/")).getFirst();
            var address = (java.net.InetSocketAddress) proxy.address();
            System.out.println(address.getHostString() + ":" + address.getPort());
        }
    }

    @Test
    void concurrentColdStartsAndOfflineReuseKeepProtocolOutputAndExitCode() throws Exception {
        Path repo = root.resolve("repository with spaces");
        Path jar = publish(repo);
        var first = start(repo, false);
        var second = start(repo, false);
        check(first, 17, "runner-output", "");
        check(second, 17, "runner-output", "");
        Files.delete(jar);
        check(start(repo, true), 17, "runner-output", "");
        try (var files = Files.walk(root.resolve("home with spaces"))) {
            Path cacheJar = files.filter(p -> p.toString().endsWith(".jar")).findFirst().orElseThrow();
            Files.writeString(cacheJar, "damaged");
        }
        check(start(repo, true), 1, "", "integrity check failed");
    }

    @Test
    void offlineKnowledgeUsesTheSelectedRunnersCacheContract() throws Exception {
        String artifact = "camel-kit-knowledge-mcp";
        String coordinate = "test.group:" + artifact + ":1.0:runner";
        Path home = root.resolve("home with spaces");
        Path legacy = home.resolve(".camel-kit/knowledge-index");
        Path index = Files.createDirectories(legacy.resolve("v1"));
        Files.writeString(index.resolve("segments_1"), "");
        Files.writeString(legacy.resolve("current"), "v1");
        for (boolean delegates : List.of(false, true)) {
            Path repo = root.resolve("repository-" + delegates);
            publish(repo, artifact, delegates);
            check(start(repo, false, coordinate), 17, "runner-output", "");
            check(start(repo, true, coordinate), 17, delegates ? "offline runner at " + home : index.toString(), "");
        }
    }

    @Test
    void failedOrInterruptedPublicationCanBeRetriedWithoutAFalseCacheHit() throws Exception {
        Path repo = root.resolve("mirror");
        check(start(repo, true), 1, "", "Offline runner cache miss");
        Path jar = publish(repo);
        Path sum = jar.resolveSibling(jar.getFileName() + ".sha256");
        String correct = Files.readString(sum);
        Files.writeString(sum, "incorrect");
        check(start(repo, false), 1, "", "checksum mismatch");
        Path dir = McpRunner.cacheDirectory(root.resolve("home with spaces/.camel-kit/mcp-runners"),
                "mirror=" + repo.toUri(), GAV);
        assertFalse(Files.exists(dir.resolve("origin.properties")));
        Files.writeString(dir.resolve("runner.part"), "partial transfer");
        Files.writeString(dir.resolve("origin.part"), "coordinate=test");
        Files.writeString(sum, correct);
        check(start(repo, false), 17, "runner-output", "");
        assertFalse(Files.exists(dir.resolve("runner.part")));
        assertFalse(Files.exists(dir.resolve("origin.part")));
    }

    @Test
    void resolverUsesTheConfiguredHttpsProxy() throws Exception {
        String proxyAddress = "127.0.0.1:23456";
        var process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=23456", "-cp",
                System.getProperty("java.class.path"), ProxyProbe.class.getName()).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor());
        assertEquals(proxyAddress, output.strip());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void killedDownloaderReleasesLockAndDoesNotPublishPartialJar() throws Exception {
        Path repo = root.resolve("repository");
        Path jar = publish(repo);
        Path original = Files.move(jar, jar.resolveSibling("complete.jar"));
        assertEquals(0, new ProcessBuilder("mkfifo", jar.toString()).start().waitFor());
        Process downloading = start(repo, false);
        try (var out = Files.newOutputStream(jar)) {
            out.write(new byte[]{1, 2, 3});
            downloading.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        } finally {
            downloading.destroyForcibly();
        }
        Files.delete(jar);
        Files.move(original, jar);
        check(start(repo, true), 1, "", "Offline runner cache miss");
        check(start(repo, false), 17, "runner-output", "");
    }

    private Path publish(Path repo) throws Exception {
        return publish(repo, "fixture", false);
    }

    private Path publish(Path repo, String artifact, boolean delegates) throws Exception {
        Path jar = repo.resolve("test/group/" + artifact + "/1.0/" + artifact + "-1.0-runner.jar");
        Files.createDirectories(jar.getParent());
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, Fixture.class.getName());
        if (delegates) {
            manifest.getMainAttributes().putValue("Camel-Kit-Offline-Index", "true");
        }
        String entry = Fixture.class.getName().replace('.', '/') + ".class";
        try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest);
             var bytes = getClass().getResourceAsStream("/" + entry)) {
            out.putNextEntry(new JarEntry(entry));
            bytes.transferTo(out);
        }
        Files.writeString(jar.resolveSibling(jar.getFileName() + ".sha256"),
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar))));
        return jar;
    }

    private Process start(Path repo, boolean offline) throws Exception {
        return start(repo, offline, GAV);
    }

    private Process start(Path repo, boolean offline, String coordinate) throws Exception {
        // Create the repository before building its URI so cold and warm starts use the same trailing slash.
        Files.createDirectories(repo);
        return new ProcessBuilder(
                List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Duser.home=" + root.resolve("home with spaces"), "-Dcamel.kit.offline=" + offline,
                        "-cp", System.getProperty("java.class.path"), McpRunner.class.getName(),
                        "--repos", "mirror=" + repo.toUri(), coordinate))
                .start();
    }

    private void check(Process process, int code, String stdout, String stderr) throws Exception {
        assertTrue(process.waitFor(25, TimeUnit.SECONDS));
        String error = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(code, process.exitValue(), error);
        assertEquals(stdout, new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip());
        assertTrue(error.contains(stderr), error);
    }
}
