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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.JarFile;

import org.apache.camel.kit.util.ConfinedPaths;
import org.apache.camel.kit.util.ProcessRunner;

/** The CLI used to run Main projects, independent of the CLI hosting the Kit plugin. */
public record CamelCli(String mode, String executable) {
    public static final CamelCli JBANG = new CamelCli("jbang", "jbang");
    public static final String RUNNER = ".camel-kit/mcp/McpRunner.java";
    public static final List<String> ASSETS = List.of("McpRunner.java", "citrus-runner-pom.xml");
    private static final String PACKAGE = "package org.apache.camel.kit.mcp;";
    private static final Duration TIMEOUT = Duration.ofSeconds(12);

    public CamelCli {
        if (!"launcher".equals(mode) && !"jbang".equals(mode)) {
            throw new IllegalArgumentException("--camel-cli must be jbang or launcher");
        }
        if (executable == null || executable.isBlank() || executable.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid Camel executable");
        }
    }

    public boolean launcher() {
        return "launcher".equals(mode);
    }

    public String mcpExecutable() {
        return launcher() ? "java" : "jbang";
    }

    public List<String> mcpCommand(String server, DistributionConfig dist) {
        String repos;
        String coordinate;
        switch (server) {
            case "camel" -> {
                repos = dist.camelMcpRepos();
                coordinate = "org.apache.camel:camel-jbang-mcp:" + dist.camelMcpVersion();
            }
            case "camel-knowledge" -> {
                repos = dist.knowledgeMcpRepos();
                coordinate = dist.knowledgeMcpGroupId() + ":camel-kit-knowledge-mcp:" + dist.knowledgeMcpVersion();
            }
            case "citrus" -> {
                repos = dist.citrusMcpRepos();
                coordinate = "org.citrusframework:citrus-mcp-server:" + dist.citrusMcpVersion();
            }
            default -> throw new IllegalArgumentException("Unknown MCP server " + server);
        }
        List<String> args = new ArrayList<>();
        args.add(mcpExecutable());
        if (!launcher())
            args.addAll(List.of("--repos", repos));
        if ("camel".equals(server))
            args.add("-Dcamel.catalog.repos=" + dist.camelCatalogRepos());
        args.add("-Dquarkus.log.level=WARN");
        if (!"camel-knowledge".equals(server))
            args.add("-Dquarkus.http.port=-1");
        if (launcher())
            args.addAll(List.of(RUNNER, "--repos", repos));
        args.add(coordinate + ":runner");
        return List.copyOf(args);
    }

    public static CamelCli configured(String mode) {
        return new CamelCli(
                mode, "launcher".equals(mode)
                        ? System.getenv().getOrDefault("CAMEL_KIT_LAUNCHER", "camel")
                        : System.getenv().getOrDefault("CAMEL_KIT_JBANG", "jbang"));
    }

    public static byte[] asset(String filename) throws IOException {
        try (var input = CamelCli.class.getResourceAsStream("/mcp/" + filename)) {
            if (input == null)
                throw new IOException("Missing packaged MCP asset " + filename);
            byte[] bytes = input.readAllBytes();
            if ("McpRunner.java".equals(filename)) {
                // JDK 22+ requires a source launcher's path to match its package.
                String source = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
                if (!source.startsWith(PACKAGE))
                    throw new IOException("Unexpected packaged MCP source");
                return source.substring(PACKAGE.length()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            return bytes;
        }
    }

    public static boolean otherAgentUsesRunner(Path root, String activeConfig) {
        for (String path : AgentRegistry.all().values().stream().map(AgentConfig::mcpConfigPath).distinct().toList()) {
            if (activeConfig.equals(path))
                continue;
            Path file = root.resolve(path);
            if (!Files.exists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                continue;
            try {
                ConfinedPaths.requirePath(root, file);
                if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024)
                    return true;
                if (Files.readString(file).contains(RUNNER))
                    return true;
            } catch (IOException | IllegalArgumentException e) {
                return true;
            }
        }
        return false;
    }

    /** Only retire a copy that Kit can identify, including the original packaged source. */
    public static boolean installedAsset(Path file) throws IOException {
        String name = file.getFileName().toString();
        if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
            return false;
        byte[] expected = asset(name);
        long length = Files.size(file);
        if (length == expected.length)
            return java.util.Arrays.equals(Files.readAllBytes(file), expected);
        return "McpRunner.java".equals(name) && length == expected.length + PACKAGE.length()
                && Files.readString(file)
                        .equals(PACKAGE + new String(expected, java.nio.charset.StandardCharsets.UTF_8));
    }

    public static CamelCli select(Path root, String explicit, String invocation) throws IOException {
        Path file = root.resolve(".camel-kit/config.properties");
        ConfinedPaths.requirePath(root, file);
        Properties config = new Properties();
        if (Files.isRegularFile(file)) {
            try (var in = Files.newInputStream(file)) {
                config.load(in);
            }
        }
        String requested = explicit != null ? explicit : config.getProperty("camel.cli");
        boolean plugin = "camel kit".equals(invocation);
        boolean launcherHost = plugin && Boolean.getBoolean("camel.launcher");
        String launcher = configured("launcher").executable();
        ProcessRunner.Result probe = null;
        if (requested == null && plugin) {
            requested = launcherHost ? "launcher" : "jbang";
        }
        if (requested == null) {
            probe = probeLauncher(launcher);
            requested = detect(probe.output(), probe.succeeded());
            if (requested == null && System.getenv("CAMEL_KIT_LAUNCHER") == null
                    && ProcessRunner.findOnPath(System.getenv("PATH"), "camel").isEmpty()) {
                requested = "jbang";
            }
        }
        if (requested == null) {
            throw new IllegalArgumentException(
                    "Cannot identify the Camel CLI. Select --camel-cli=jbang or --camel-cli=launcher.");
        }
        CamelCli selected = configured(requested);
        if (selected.launcher() && !sourceLauncherAvailable()) {
            throw new IllegalArgumentException(
                    "Launcher mode needs a JDK 21+ with the jdk.compiler module. Put its bin directory on PATH.");
        }
        if (launcherHost && selected.launcher() && System.getenv("CAMEL_KIT_LAUNCHER") == null) {
            return selected;
        }
        if (selected.launcher()) {
            if (probe == null) {
                probe = probeLauncher(launcher);
            }
            if (launcherVersion(probe) == null) {
                throw new IllegalArgumentException(
                        "Camel Launcher unavailable or incompatible at " + launcher
                                                   + ". Set CAMEL_KIT_LAUNCHER to its distribution script.");
            }
        } else if (versionLine(ProcessRunner.run(TIMEOUT, selected.executable(), "version")) == null) {
            throw new IllegalArgumentException(
                    "JBang unavailable at " + selected.executable() + ". Set CAMEL_KIT_JBANG to its executable.");
        }
        return selected;
    }

    public static boolean sourceLauncherAvailable() {
        var result = ProcessRunner.run(TIMEOUT, "java", "--list-modules");
        return result.succeeded() && result.output().lines().anyMatch(line -> {
            var version = java.util.regex.Pattern.compile("jdk[.]compiler@([0-9]+).*").matcher(line.strip());
            return version.matches() && Integer.parseInt(version.group(1)) >= 21;
        });
    }

    public static String launcherVersion(ProcessRunner.Result probe) {
        if (!probe.succeeded() || "jbang".equals(detect(probe.output(), true))) {
            return null;
        }
        return versionLine(probe);
    }

    private static String versionLine(ProcessRunner.Result probe) {
        if (!probe.succeeded()) {
            return null;
        }
        return probe.output().lines().map(String::strip)
                .filter(value -> value.matches("[0-9]+([.][0-9]+){1,3}([.-][A-Za-z0-9.-]+)?"))
                .findFirst().orElse(null);
    }

    public static ProcessRunner.Result probeLauncher(String executable) {
        // The JDK reports the entry point even through a renamed distribution script.
        String options = System.getenv().getOrDefault("JDK_JAVA_OPTIONS", "") + " -XshowSettings:properties";
        return ProcessRunner.run(null, TIMEOUT, Map.of("JDK_JAVA_OPTIONS", options), executable, "--version");
    }

    static String detect(String output, boolean succeeded) {
        if (!succeeded)
            return null;
        for (String line : output.lines().map(String::strip).toList()) {
            String prefix = "sun.java.command = ";
            String suffix = " --version";
            if (!line.startsWith(prefix) || !line.endsWith(suffix))
                continue;
            String main = line.substring(prefix.length(), line.length() - suffix.length());
            if (main.equals("main.CamelJBang"))
                return "jbang";
            String entry = "org.apache.camel.dsl.jbang.launcher.CamelLauncher";
            if (main.equals(entry))
                return "launcher";
            if (main.endsWith(".jar")) {
                try (var archive = new JarFile(Path.of(main).toFile())) {
                    var attrs = archive.getManifest().getMainAttributes();
                    if (entry.equals(attrs.getValue("Start-Class")) || entry.equals(attrs.getValue("Main-Class")))
                        return "launcher";
                } catch (IOException | RuntimeException ignored) {
                    // A wrapper without verifiable launch metadata needs an explicit selection.
                }
            }
        }
        return null;
    }
}
