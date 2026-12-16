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
package org.apache.camel.kit.service;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.apache.camel.kit.catalog.CitrusSchemaDownloader;
import org.apache.camel.kit.config.AgentConfig;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.config.CamelCli;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.generator.AgentGenerator;
import org.apache.camel.kit.generator.AgentGeneratorFactory;
import org.apache.camel.kit.generator.AtomicFileWriter;
import org.apache.camel.kit.generator.GeneratedAssetPreflight;
import org.apache.camel.kit.generator.InitContext;
import org.apache.camel.kit.generator.InvalidAgentConfigurationException;
import org.apache.camel.kit.generator.ManagedFiles;
import org.apache.camel.kit.generator.QuteTemplateEngine;
import org.apache.camel.kit.graph.GraphBuildResult;
import org.apache.camel.kit.graph.GraphSerializer;
import org.apache.camel.kit.graph.ParserDiagnostic;
import org.apache.camel.kit.graph.ProjectDiscovery;
import org.apache.camel.kit.graph.ProjectDiscovery.DiscoveryResult;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;
import org.apache.camel.kit.graph.parser.GraphParser;
import org.apache.camel.kit.graph.parser.MavenProperties;
import org.apache.camel.kit.packs.MigrationPackRegistry;
import org.apache.camel.kit.packs.MigrationPackSelector;
import org.apache.camel.kit.util.ConfinedPaths;
import org.apache.camel.kit.util.ProcessRunner;
import org.apache.camel.kit.util.TemplateUtils;
import org.apache.camel.kit.workflow.MigrationParsers;
import org.apache.camel.kit.workflow.SkillCatalog;

import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;

/**
 * Initializes Camel-Kit workspaces.
 */
public class InitService {

    private static final String MAVEN_WRAPPER_VERSION = "3.9.9";

    /** Upper bound for the opt-in baseline test run. */
    private static final long BASELINE_TEST_TIMEOUT_SECONDS = 600;

    /** A reactor is a handful of modules; a POM graph larger than this is not an aggregator tree being walked. */
    private static final int MAX_REACTOR_POMS = 256;

    /**
     * Reports what initialization would do to each file an existing project may already own, without writing anything.
     * Runs the same validation as {@link #initialize}, so a request that would be rejected is rejected here too.
     */
    public List<ManagedFiles.Change> preview(InitRequest request) throws Exception {
        resolveMigration(request.targetDir(), request);
        AgentConfig agent = AgentRegistry.get(request.agentName());
        if (agent == null) {
            throw new IllegalArgumentException(AgentRegistry.unsupportedAgentMessage(request.agentName()));
        }
        Path targetDir = request.targetDir();
        Path skillsDir = targetDir.resolve(agent.skillsDirectory());
        Path commandsDir = agent.generatesCommandStubs() ? targetDir.resolve(agent.commandDirectory()) : skillsDir;
        ManagedFiles files = managedFiles(request);
        InitContext genCtx = new InitContext(
                agent, request.agentName(), commandsDir, skillsDir, targetDir,
                request.commandPrefix(), request.distribution(), request.withCitrusMcp(), request.printer(), files,
                request.cli());
        requireConfinedOutputs(targetDir, genCtx, isExistingCamelProject(targetDir, request.sourcePlatform()));
        var prepared = AgentGeneratorFactory.create(request.agentName()).prepareCatalog(genCtx, true);

        Set<Path> shared = new LinkedHashSet<>();
        shared.add(targetDir.resolve("AGENTS.md"));
        for (var template : AgentRegistry.descriptor(request.agentName()).templates()) {
            shared.add(targetDir.resolve(template.target()));
        }
        shared.add(targetDir.resolve("docs/constitution.md"));
        List<ManagedFiles.Change> changes = new ArrayList<>(prepared.catalog().changes());
        for (Path file : shared) {
            if (files.isShared(file)) {
                changes.add(change(targetDir, file, files.plan(file)));
            }
        }
        for (Map.Entry<Path, ManagedFiles.Action> wrapperFile : mavenWrapperPlan(targetDir, files).entrySet()) {
            changes.add(change(targetDir, wrapperFile.getKey(), wrapperFile.getValue()));
        }
        for (String name : CamelCli.ASSETS) {
            Path asset = targetDir.resolve(".camel-kit/mcp").resolve(name);
            if (request.cli().launcher()) {
                changes.add(change(targetDir, asset,
                        Files.exists(asset) ? ManagedFiles.Action.REFRESH : ManagedFiles.Action.CREATE));
            } else if (Files.exists(asset)) {
                changes.add(change(targetDir, asset,
                        CamelCli.installedAsset(asset)
                                && !CamelCli.otherAgentUsesRunner(targetDir, agent.mcpConfigPath())
                                        ? ManagedFiles.Action.REMOVE : ManagedFiles.Action.PRESERVE));
            }
        }
        Path mcpConfig = targetDir.resolve(agent.mcpConfigPath());
        changes.add(change(targetDir, mcpConfig,
                !Files.exists(mcpConfig) ? ManagedFiles.Action.CREATE
                        : files.requestedMcpTools(agent.mcpConfigPath()) ? ManagedFiles.Action.RESET_TOOLS
                        : ManagedFiles.Action.MERGE));
        return changes;
    }

    private static ManagedFiles managedFiles(InitRequest request) throws IOException {
        List<String> replacements = new ArrayList<>(request.replace());
        if (request.replaceWrapper()) {
            for (String path : List.of("mvnw", "mvnw.cmd", ".mvn/wrapper/maven-wrapper.properties")) {
                if (Files.exists(request.targetDir().resolve(path), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    replacements.add(path);
                }
            }
        }
        return ManagedFiles.open(request.targetDir(), replacements, request.agentName());
    }

    private static ManagedFiles.Change change(Path targetDir, Path file, ManagedFiles.Action action) {
        return new ManagedFiles.Change(targetDir.relativize(file).toString().replace('\\', '/'), action, null);
    }

    /**
     * What happens to each Maven wrapper file, shared by preview and execution.
     *
     * <p>
     * A project without a wrapper of its own gets the complete wrapper. Once any wrapper file belongs to the project,
     * Camel-Kit adds no further file to it: it writes only files that are already its own or were named for
     * replacement, and leaves the rest untouched.
     */
    private static Map<Path, ManagedFiles.Action> mavenWrapperPlan(Path projectDir, ManagedFiles files)
            throws IOException {
        Map<Path, ManagedFiles.Action> plan = new LinkedHashMap<>();
        for (String wrapperFile : List.of(".mvn/wrapper/maven-wrapper.properties", "mvnw", "mvnw.cmd")) {
            Path file = projectDir.resolve(wrapperFile);
            plan.put(file, files.plan(file));
        }
        if (plan.containsValue(ManagedFiles.Action.PRESERVE)) {
            plan.values().removeIf(action -> action == ManagedFiles.Action.CREATE);
        }
        return plan;
    }

    public InitResult initialize(InitRequest request) throws Exception {
        AgentConfig agent = AgentRegistry.get(request.agentName());
        if (agent == null) {
            throw new IllegalArgumentException(AgentRegistry.unsupportedAgentMessage(request.agentName()));
        }

        Path targetDir = request.targetDir();
        Path camelKitDir = targetDir.resolve(".camel-kit");
        Path skillsDir = targetDir.resolve(agent.skillsDirectory());
        Path commandsDir = agent.generatesCommandStubs()
                ? targetDir.resolve(agent.commandDirectory())
                : skillsDir;
        Path docsDir = targetDir.resolve("docs");
        String citrusVersion = request.resolvedCitrusVersion();

        boolean isExistingProject = isExistingCamelProject(targetDir, request.sourcePlatform());
        // The preview must make the same source-choice decision as initialization before it claims
        // that the workspace can be written.
        MigrationResolution migration = resolveMigration(targetDir, request);
        if (request.dryRun()) {
            return performDryRun(request, agent);
        }

        // Opened before anything is written: a workspace is recognized as existing only by what was there on entry.
        ManagedFiles files = managedFiles(request);
        InitContext genCtx = new InitContext(
                agent, request.agentName(), commandsDir,
                skillsDir, targetDir,
                request.commandPrefix(), request.distribution(), request.withCitrusMcp(), request.printer(), files,
                request.cli());
        AgentGenerator generator = AgentGeneratorFactory.create(request.agentName());
        requireConfinedOutputs(targetDir, genCtx, isExistingProject);
        var prepared = generator.prepareCatalog(genCtx, false);

        List<Path> createdPaths = new ArrayList<>();
        List<InitWarning> warnings = new ArrayList<>();
        InitProgress progress = request.progress();

        progress.startTask("\uD83D\uDCC1", "Creating project structure");
        createProjectStructure(
                targetDir, camelKitDir, docsDir, createdPaths);
        progress.finishTask();

        Properties previous;
        try {
            progress.startTask("\uD83D\uDCDD", "Writing configuration");
            files.beginCatalogTracking();
            previous = createConfigFile(camelKitDir, request.projectName(), request.agentName(), agent, request,
                    migration, createdPaths,
                    isExistingProject);
            createConstitution(docsDir, request, files, createdPaths);
            copyAdditionalTemplates(camelKitDir.resolve("templates"), createdPaths);
            progress.finishTask();

            progress.startTask("\uD83E\uDD16", "Generating " + agent.name() + " workspace");
            prepared.generate();
            files.recordCatalogFiles(genCtx);
            progress.finishTask();

            progress.startTask("\uD83D\uDD0C", "Configuring Maven wrapper");
            if (createMavenWrapper(targetDir, files, createdPaths)) {
                request.reporter().mavenWrapperCreated(MAVEN_WRAPPER_VERSION);
            } else {
                request.reporter().mavenWrapperPreserved();
            }
            progress.finishTask();
        } finally {
            files.save();
        }
        for (ManagedFiles.Change conflict : files.conflicts()) {
            request.reporter().conflict(conflict);
        }
        for (String unused : files.unusedReplacements()) {
            reportWarning(request, warnings, "--replace " + unused + " had no effect: no existing file was replaced.");
        }

        progress.startTask("\uD83D\uDD0D", "Building project graph");
        InitGraphSummary graph = buildProjectGraph(targetDir, camelKitDir, request, warnings, createdPaths, previous,
                migration);
        progress.finishTask();

        int citrusSchemaCount = 0;
        if (!request.noFetch()) {
            // After graph build: runtime detection may have rewritten project.camelVersion (and forage.version).
            cacheForageCatalog(camelKitDir, request, warnings);
            progress.startTask("\u2B07\uFE0F", "Downloading Citrus schemas");
            citrusSchemaCount = fetchCitrusSchemas(camelKitDir, citrusVersion, request, warnings);
            progress.finishTask();
        }

        return new InitResult(
                request.projectName(), request.agentName(), agent, targetDir, camelKitDir, commandsDir, skillsDir,
                citrusVersion, citrusSchemaCount, MAVEN_WRAPPER_VERSION, graph, createdPaths, warnings,
                files.conflicts());
    }

    /** Files init writes under {@code .camel-kit/} for an existing project (recorded baseline). */
    private static final List<String> BASELINE_OUTPUTS = List.of(
            ".camel-kit/baseline-routes.txt", ".camel-kit/baseline-tests.txt",
            ".camel-kit/baseline-contracts.txt", ".camel-kit/baseline-test-results.json");

    private void requireConfinedOutputs(Path targetDir, InitContext genCtx, boolean existingProject)
            throws IOException {
        Set<Path> outputs = new LinkedHashSet<>();
        for (String relative : List.of(".camel-kit/.cache", ".camel-kit/config.properties",
                ManagedFiles.LEDGER, ".camel-kit/project-graph.json", ".mvn/wrapper/maven-wrapper.properties", "mvnw",
                "mvnw.cmd",
                "AGENTS.md", "CLAUDE.md",
                "docs/constitution.md", "docs/flows", "test/data", "schemas")) {
            outputs.add(Path.of(relative));
        }
        if (existingProject) {
            BASELINE_OUTPUTS.forEach(relative -> outputs.add(Path.of(relative)));
        }
        try {
            for (Path output : outputs) {
                ConfinedPaths.requirePath(targetDir, targetDir.resolve(output));
            }
            ConfinedPaths.requireTree(targetDir, targetDir.resolve(".camel-kit/templates"));
            ConfinedPaths.requireTree(targetDir, targetDir.resolve(ManagedFiles.PROPOSALS));
            GeneratedAssetPreflight.check(genCtx);
        } catch (AccessDeniedException e) {
            throw InvalidAgentConfigurationException.unreadableDirectory(e);
        } catch (IOException e) {
            throw new InvalidAgentConfigurationException("Initialization aborted: " + e.getMessage(), e);
        }
    }

    private void createProjectStructure(
            Path targetDir, Path camelKitDir, Path docsDir, List<Path> createdPaths)
            throws Exception {
        createDirectory(targetDir, createdPaths);
        createDirectory(camelKitDir, createdPaths);
        createDirectory(docsDir.resolve("flows"), createdPaths);
        createDirectory(camelKitDir.resolve("templates"), createdPaths);
        createDirectory(camelKitDir.resolve(".cache"), createdPaths);
        createDirectory(targetDir.resolve("test/data"), createdPaths);
        createDirectory(targetDir.resolve("schemas"), createdPaths);
    }

    private void createDirectory(Path path, List<Path> createdPaths) throws Exception {
        Files.createDirectories(path);
        createdPaths.add(path);
    }

    private Properties createConfigFile(
            Path dir,
            String name,
            String agentName,
            AgentConfig agent,
            InitRequest request,
            MigrationResolution migration,
            List<Path> createdPaths,
            boolean isExistingProject)
            throws Exception {
        Path configFile = dir.resolve("config.properties");
        Properties config = new Properties();
        if (Files.isRegularFile(configFile)) {
            // Reinitialization keeps properties it does not manage, such as ones the user added.
            try (var in = Files.newInputStream(configFile)) {
                config.load(in);
            }
        }
        Properties previous = (Properties) config.clone();
        // Discovery must not retain constraints from an earlier scan when declarations disappear or conflict.
        for (String key : List.of("project.runtime", "project.camelVersion", "project.detectedCamelVersion",
                "project.needsResolvedCore", "project.mavenInputs", "project.applicationBom", "project.catalogBom",
                "project.catalogVersion",
                "project.platformBomVersion",
                "project.detectedPlatformBomVersion",
                "project.springBootVersion",
                "project.primaryDsl", "project.dslTypes", "project.hasTests", "project.baselineTestStatus",
                "project.routeCount", "project.contractFilesCount", "project.discoveryGaps",
                "project.unsupportedCombination", "project.modules", "project.moduleCount", "project.beansCount",
                "project.configFilesCount", "project.unsupportedVersion", "project.unsupportedReason",
                "forage.version")) {
            config.remove(key);
        }
        config.setProperty("camel.cli", request.cli().mode());
        config.setProperty("camel.mcp.version", request.distribution().camelMcpVersion());
        config.setProperty("camel.mcp.repos", request.distribution().camelMcpRepos());
        config.setProperty("knowledge.mcp.group-id", request.distribution().knowledgeMcpGroupId());
        config.setProperty("knowledge.mcp.version", request.distribution().knowledgeMcpVersion());
        config.setProperty("knowledge.mcp.repos", request.distribution().knowledgeMcpRepos());
        config.setProperty("citrus.mcp.repos", request.distribution().citrusMcpRepos());
        config.setProperty("project.name", name);
        config.setProperty("project.type", isExistingProject ? "existing" : "greenfield");
        config.setProperty("project.command-prefix", request.commandPrefix());
        config.setProperty("agent.name", agentName);
        config.setProperty("agent.folder", agent.folder());
        config.setProperty("citrus.version", request.resolvedCitrusVersion());
        config.setProperty("camel.catalog.repos", request.distribution().camelCatalogRepos());
        if (request.withCitrusMcp()) {
            config.setProperty("citrus.mcp.version", request.distribution().citrusMcpVersion());
            config.setProperty("citrus.mcp.enabled", "true");
        } else {
            config.setProperty("citrus.mcp.enabled", "false");
            config.remove("citrus.mcp.version");
        }
        // For greenfield projects only: seed distribution defaults
        // Existing projects get versions from discovery in updateConfigWithRuntime
        if (!isExistingProject) {
            writeVersionConfig(config, request.distribution(), "main");
        }
        if (migration.packId() != null) {
            config.setProperty("project.sourcePlatform", migration.packId());
            String savedPath = migration.sourcePath().toString().replace('\\', '/');
            config.setProperty("project.sourcePath", savedPath.isEmpty() ? "." : savedPath);
        } else {
            config.remove("project.sourcePlatform");
            config.remove("project.sourcePath");
        }

        var out = new ByteArrayOutputStream();
        config.store(out, "Camel-Kit Project Configuration");
        AtomicFileWriter.write(configFile, out.toByteArray());
        createdPaths.add(configFile);
        return previous;
    }

    private void cacheForageCatalog(Path camelKitDir, InitRequest request, List<InitWarning> warnings)
            throws Exception {
        Properties config = new Properties();
        try (var in = Files.newInputStream(camelKitDir.resolve("config.properties"))) {
            config.load(in);
        }
        String forageVersion = config.getProperty("forage.version");
        if (forageVersion == null) {
            return;
        }
        try {
            new ForageCatalogService().cache(camelKitDir, request.distribution().forageCatalogArtifact(),
                    forageVersion);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            reportWarning(request, warnings,
                    "Forage catalog could not be cached (interrupted) — Forage support disabled for this "
                                             + "workspace; skills fall back to component properties/beans.");
        } catch (Exception e) {
            reportWarning(request, warnings,
                    "Forage catalog could not be cached (" + e.getMessage()
                                             + ") — Forage support disabled for this workspace; skills fall back to component properties/beans.");
        }
    }

    private void createConstitution(Path dir, InitRequest request, ManagedFiles files, List<Path> createdPaths)
            throws Exception {
        QuteTemplateEngine qute = new QuteTemplateEngine();
        String template = TemplateUtils.readTemplate("templates/constitution.md");

        String content = qute.renderString(template, Map.of(
                "DATE", LocalDate.now(ZoneId.systemDefault()).toString(),
                "CAMEL_VERSION", request.distribution().camelMainVersion()));
        Path constitution = dir.resolve("constitution.md");
        if (files.write(constitution, content)) {
            createdPaths.add(constitution);
        }
    }

    private void copyAdditionalTemplates(Path templatesDir, List<Path> createdPaths) throws Exception {
        String[] additionalTemplates = {
                "patterns-foundational.md",
                "patterns-error-handling.md",
                "patterns-deployment.md",
                "yaml-structure.md",
                "yaml-components.md",
                "yaml-examples.md",
                "validation-completeness.md",
                "validation-constitution.md",
                "validation-testing.md",
                "flow.md",
                "pom-quarkus.xml",
                "pom-spring-boot.xml"
        };
        for (String template : additionalTemplates) {
            String content = TemplateUtils.readTemplate("templates/" + template);
            Path target = templatesDir.resolve(template);
            AtomicFileWriter.write(target, content);
            createdPaths.add(target);
        }
    }

    /**
     * Installs the Maven wrapper files selected by {@link #mavenWrapperPlan}.
     *
     * @return {@code false} when a wrapper file of the project's own was preserved
     */
    private boolean createMavenWrapper(Path projectDir, ManagedFiles files, List<Path> createdPaths)
            throws Exception {
        Map<Path, ManagedFiles.Action> plan = mavenWrapperPlan(projectDir, files);
        String wrapperProps
                = String.format(Locale.ROOT,
                        """
                                distributionUrl=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%s/apache-maven-%s-bin.zip
                                wrapperUrl=https://repo.maven.apache.org/maven2/org/apache/maven/wrapper/maven-wrapper/3.3.2/maven-wrapper-3.3.2.jar
                                """,
                        MAVEN_WRAPPER_VERSION, MAVEN_WRAPPER_VERSION);
        Map<String, String> contents = new LinkedHashMap<>();
        contents.put(".mvn/wrapper/maven-wrapper.properties", wrapperProps);
        contents.put("mvnw", TemplateUtils.readTemplate("maven/mvnw"));
        contents.put("mvnw.cmd", TemplateUtils.readTemplate("maven/mvnw.cmd"));

        boolean preserved = false;
        for (Map.Entry<String, String> content : contents.entrySet()) {
            Path file = projectDir.resolve(content.getKey());
            ManagedFiles.Action action = plan.get(file);
            if (action == ManagedFiles.Action.PRESERVE) {
                files.preserve(file);
                preserved = true;
            } else if (action != null && files.write(file, content.getValue())) {
                if ("mvnw".equals(content.getKey())) {
                    file.toFile().setExecutable(true);
                }
                createdPaths.add(file);
            }
        }
        return !preserved;
    }

    private InitGraphSummary buildProjectGraph(
            Path targetDir,
            Path camelKitDir,
            InitRequest request,
            List<InitWarning> warnings,
            List<Path> createdPaths, Properties previous,
            MigrationResolution migration)
            throws Exception {
        Path graphFile = camelKitDir.resolve("project-graph.json");
        try {
            GraphBuildResult result = migration.result();
            if (!result.successful()) {
                String summary = result.failureSummary();
                reportWarning(request, warnings, "Could not build project graph: " + summary);
                recordUnresolvedDiscovery(camelKitDir, summary);
                return null;
            }
            for (ParserDiagnostic diagnostic : result.warningDiagnostics()) {
                reportWarning(request, warnings, "Project graph warning: " + diagnostic.summary());
            }
            ProjectGraph projectGraph = result.graph();
            Path graphRoot = targetDir.resolve(migration.sourcePath()).normalize();
            Path temporary = Files.createTempFile(camelKitDir, "project-graph-", ".json");
            try {
                GraphSerializer.write(projectGraph, temporary, graphRoot.toAbsolutePath().toString());
                AtomicFileWriter.replace(temporary, graphFile);
            } finally {
                Files.deleteIfExists(temporary);
            }
            createdPaths.add(graphFile);
            if (projectGraph.nodeCount() > 0) {
                String detectedProjectType = detectProjectType(projectGraph, request, warnings);
                GraphBuildResult runtimeResult = withSelectedMavenAncestry(migration, projectGraph, result);
                String detectedRuntime
                        = updateConfigWithRuntime(
                                camelKitDir, runtimeResult, request, warnings, graphRoot, targetDir, previous);
                InitGraphSummary graph = new InitGraphSummary(
                        graphFile,
                        projectGraph.nodeCount(),
                        projectGraph.edgeCount(),
                        detectedProjectType,
                        detectedRuntime);
                request.reporter().graphBuilt(graph);
                return graph;
            }
            InitGraphSummary graph = new InitGraphSummary(graphFile, 0, 0, "", "");
            request.reporter().graphBuilt(graph);
            return graph;
        } catch (AmbiguousMigrationSourceException e) {
            throw e;
        } catch (IllegalStateException e) {
            // Rethrow fatal errors for existing projects (e.g., undetectable Camel version)
            // Graph parse failures are converted to warnings instead
            if (e.getMessage() != null && e.getMessage().contains("Cannot detect Camel version")) {
                throw e;
            }
            reportWarning(request, warnings, "Could not build project graph: " + e.getMessage());
            recordUnresolvedDiscovery(camelKitDir, e.getMessage());
            return null;
        } catch (Exception e) {
            reportWarning(request, warnings, "Could not build project graph: " + e.getMessage());
            recordUnresolvedDiscovery(camelKitDir, e.getMessage());
            return null;
        }
    }

    private MigrationResolution resolveMigration(Path targetDir, InitRequest request) throws Exception {
        SkillCatalog catalog = MigrationParsers.catalogForAvailablePacks();
        GraphBuildResult discovery = MigrationParsers.newGraphBuilder(catalog, null).buildWithDiagnostics(targetDir);
        if (!discovery.successful()) {
            Properties existing = new Properties();
            Path configFile = targetDir.resolve(".camel-kit/config.properties");
            if (Files.isRegularFile(configFile)) {
                try (var input = Files.newInputStream(configFile)) {
                    existing.load(input);
                }
            }
            String previousPack = existing.getProperty("project.sourcePlatform");
            Path previousScope = Path.of(existing.getProperty("project.sourcePath", ".")).normalize();
            return new MigrationResolution(discovery, previousPack, previousScope, discovery.graph());
        }
        Set<String> packIds = MigrationParsers.availablePackIds(catalog);
        MigrationPackSelector selector = new MigrationPackSelector(
                MigrationPackRegistry.getAllPacks().stream()
                        .filter(pack -> packIds.contains(pack.packId())).toList());
        String requestedPack = request.sourcePlatform();
        if (requestedPack == null || requestedPack.isBlank()) {
            requestedPack = "auto";
        }
        var selected = selector.selectPack(discovery.graph(), requestedPack);
        if (!"auto".equalsIgnoreCase(requestedPack) && selected.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unknown or unavailable migration source platform '" + requestedPack
                                               + "'. Available: " + packIds);
        }
        if (selected.isEmpty() && selector.isMixedProject(discovery.graph())) {
            var candidates = selector.getDetectionResults(discovery.graph(), targetDir);
            List<String> choices = new ArrayList<>();
            for (var candidate : candidates) {
                choices.add("--source-platform " + candidate.packId + " (" + candidate.sourcePath + ")");
            }
            throw new AmbiguousMigrationSourceException(
                    "Multiple migration sources detected. Rerun init with one choice: " + String.join(" or ", choices));
        }
        if (selected.isEmpty()) {
            return new MigrationResolution(discovery, null, Path.of("."), discovery.graph());
        }
        var pack = selected.get();
        List<Path> sourcePaths = pack.detectSourcePaths(discovery.graph());
        if (sourcePaths.size() > 1) {
            throw new AmbiguousMigrationSourceException(
                    "Several " + pack.packId() + " application modules were detected: " + sourcePaths
                                                        + ". Run init --here --source-platform " + pack.packId()
                                                        + " from the single module you want to migrate.");
        }
        Optional<Path> detectedSourcePath = sourcePaths.stream().findFirst()
                .or(() -> pack.detectSourcePath(discovery.graph()));
        if (detectedSourcePath.isEmpty() && pack.sourcePathRequired(discovery.graph())) {
            throw new AmbiguousMigrationSourceException(
                    "No application module for migration source " + pack.packId()
                                                        + " could be identified. Choose a source directory and rerun init.");
        }
        Path sourcePath = detectedSourcePath.orElse(Path.of("."));
        Path scope = targetDir.resolve(sourcePath).normalize();
        if (!scope.startsWith(targetDir.normalize()) || !Files.isDirectory(scope)) {
            scope = targetDir;
            sourcePath = Path.of(".");
        }
        // The scoped build narrows the graph to the selected module, but Maven resolves that module against the
        // POMs above it, so inheritance is still read up to the directory init was pointed at.
        GraphBuildResult result = MigrationParsers.newGraphBuilder(catalog, null, pack.packId())
                .withMavenResolutionRoot(targetDir)
                .buildWithDiagnostics(scope);
        if (!result.successful()) {
            throw new IllegalStateException(result.failureSummary());
        }
        return new MigrationResolution(result, pack.packId(), sourcePath, discovery.graph());
    }

    /** Retain only the selected module's local Maven parent metadata when runtime discovery needs inherited values. */
    private static GraphBuildResult withSelectedMavenAncestry(
            MigrationResolution migration, ProjectGraph scopedGraph, GraphBuildResult scopedResult) {
        if (migration.packId() == null || migration.discoveryGraph() == null) {
            return scopedResult;
        }
        // Every comparison below is between relative POM names, so both sides use the parser's representation.
        String appPom = normalizedPath(migration.sourcePath().resolve("pom.xml").normalize().toString());
        ProjectGraph discovery = migration.discoveryGraph();
        Map<String, Map<String, String>> pomsByCoordinate = new LinkedHashMap<>();
        discovery.findByType(NodeType.MAVEN_ARTIFACT).stream().map(node -> node.properties())
                .filter(fields -> fields.getOrDefault("file", "").endsWith("pom.xml"))
                .forEach(fields -> pomsByCoordinate.put(mavenCoordinate(fields), fields));

        Set<String> ancestryFiles = new LinkedHashSet<>();
        String currentFile = appPom;
        while (ancestryFiles.add(currentFile)) {
            String declaringFile = currentFile;
            Optional<Map<String, String>> parent = discovery.findByType(NodeType.CONFIG_PROPERTY).stream()
                    .map(node -> node.properties())
                    .filter(fields -> "parent".equals(fields.get("kind"))
                            && declaringFile.equals(normalizedPath(fields.get("file"))))
                    .findFirst();
            if (parent.isEmpty()) {
                break;
            }
            Map<String, String> parentFields = parent.get();
            Map<String, String> parentPom = pomsByCoordinate.get(mavenCoordinate(parentFields));
            if (parentPom == null) {
                break;
            }
            String parentFile = normalizedPath(parentPom.get("file"));
            if (parentFile.equals(currentFile)) {
                break;
            }
            currentFile = parentFile;
        }
        if (ancestryFiles.size() <= 1) {
            return scopedResult;
        }
        // Keep the nearest imported BOM for each coordinate along the selected module's inheritance chain. This
        // preserves effective parent platform/framework constraints while allowing a child import to supersede the
        // same BOM from an ancestor.
        Set<String> effectiveBomIds = new LinkedHashSet<>();
        Set<String> seenBomCoordinates = new LinkedHashSet<>();
        for (String file : ancestryFiles) {
            for (var node : discovery.findByType(NodeType.CONFIG_PROPERTY)) {
                Map<String, String> fields = node.properties();
                if (file.equals(normalizedPath(fields.get("file"))) && "managed".equals(fields.get("kind"))
                        && "pom".equals(fields.get("type")) && "import".equals(fields.get("scope"))) {
                    String coordinate = fields.getOrDefault("groupId", "") + ":"
                                        + fields.getOrDefault("artifactId", "") + ":"
                                        + fields.getOrDefault("type", "pom");
                    if (seenBomCoordinates.add(coordinate)) {
                        effectiveBomIds.add(node.id());
                    }
                }
            }
        }
        Map<String, String> moduleProperties = effectiveProperties(discovery, ancestryFiles, appPom);
        ProjectGraph runtimeGraph = new ProjectGraph();
        runtimeGraph.merge(scopedGraph);
        discovery.findByType(NodeType.CONFIG_PROPERTY).stream()
                .filter(node -> {
                    Map<String, String> fields = node.properties();
                    if (!fields.containsKey("kind")) {
                        return false;
                    }
                    String file = normalizedPath(fields.get("file"));
                    if (appPom.equals(file)) {
                        return true;
                    }
                    if (!ancestryFiles.contains(file)) {
                        return false;
                    }
                    // The selected application's POM already contains effective Camel version evidence. Keep its
                    // nearest inherited BOM imports and parent links for runtime/platform discovery, plus inherited
                    // Fuse evidence, but do not merge superseded Camel properties from ancestors.
                    return "parent".equals(fields.get("kind")) || effectiveBomIds.contains(node.id())
                            || org.apache.camel.kit.graph.RuntimeDetector.isFuseEvidence(fields);
                })
                .map(node -> inSelectedModuleContext(node, moduleProperties))
                .forEach(runtimeGraph::addNode);
        return new GraphBuildResult(runtimeGraph, scopedResult.diagnostics());
    }

    /**
     * The Maven properties in effect for the selected module: its own declarations, then each ancestor's in turn, so a
     * nearer declaration wins exactly as Maven resolves inherited properties. A reference can span the levels — a
     * parent may define one property in terms of another that the module, or an intermediate parent, overrides — so the
     * whole chain is needed, not just what the module itself declares. Maven's built-in project coordinates are part of
     * that context too: an ancestor may import a BOM at {@code ${project.version}}, which resolves against the module
     * that inherits it rather than the POM that wrote it.
     */
    private static Map<String, String> effectiveProperties(
            ProjectGraph discovery, Set<String> ancestryFiles, String appPom) {
        Map<String, Map<String, String>> declarations = new LinkedHashMap<>();
        for (var node : discovery.findByType(NodeType.CONFIG_PROPERTY)) {
            Map<String, String> fields = node.properties();
            if (!"module-property".equals(fields.get("kind"))) {
                continue;
            }
            String file = normalizedPath(fields.get("file"));
            if (file != null && fields.get("property") != null && fields.get("value") != null) {
                declarations.computeIfAbsent(file, key -> new LinkedHashMap<>())
                        .put(fields.get("property"), fields.get("value"));
            }
        }
        Map<String, String> effective = new LinkedHashMap<>();
        for (String file : ancestryFiles) {
            declarations.getOrDefault(file, Map.of()).forEach(effective::putIfAbsent);
        }
        // Set last, and overriding: these come from the selected module's model, which in Maven wins over a
        // <properties> declaration of the same name. The POM parser builds its own context the same way.
        discovery.findByType(NodeType.MAVEN_ARTIFACT).stream()
                .map(node -> node.properties())
                .filter(fields -> appPom.equals(normalizedPath(fields.get("file"))))
                .findFirst()
                .ifPresent(fields -> List.of("groupId", "artifactId", "version").forEach(coordinate -> {
                    String value = fields.get(coordinate);
                    if (value != null) {
                        effective.put("project." + coordinate, value);
                    }
                }));
        return effective;
    }

    /**
     * An inherited declaration carries the version its own POM resolved, but the module that inherits it may override a
     * property the declaration references, directly or through another property. Re-resolving the recorded expression
     * against the module's effective properties gives the version Maven would use here. An expression this chain cannot
     * resolve is left unresolved rather than falling back to the ancestor's value, which was interpolated in a
     * different property context.
     */
    private static GraphNode inSelectedModuleContext(GraphNode node, Map<String, String> moduleProperties) {
        Map<String, String> fields = node.properties();
        String expression = fields.get("versionExpression");
        if (expression == null) {
            return node;
        }
        String resolved = resolveInProperties(expression, moduleProperties);
        String version = resolved != null ? resolved : expression;
        if (version.equals(fields.get("version"))) {
            return node;
        }
        Map<String, String> overridden = new LinkedHashMap<>(fields);
        overridden.put("version", version);
        return new GraphNode(node.id(), node.type(), Map.copyOf(overridden));
    }

    /**
     * Resolve a {@code ${property}} chain, or null when these properties do not define every reference in it or its
     * expansion runs away. A reference may be only part of the value, as in {@code 2.7.${boot.patch}}.
     */
    private static String resolveInProperties(String expression, Map<String, String> properties) {
        String value = MavenProperties.interpolate(expression, properties::get);
        return value == null || value.contains("${") ? null : value;
    }

    private static String normalizedPath(String file) {
        return file == null ? null : file.replace('\\', '/');
    }

    private static String mavenCoordinate(Map<String, String> fields) {
        return fields.getOrDefault("groupId", "") + ":" + fields.getOrDefault("artifactId", "") + ":"
               + fields.getOrDefault("version", "");
    }

    private record MigrationResolution(
            GraphBuildResult result, String packId, Path sourcePath, ProjectGraph discoveryGraph) {
    }

    private static final class AmbiguousMigrationSourceException extends IllegalArgumentException {
        private AmbiguousMigrationSourceException(String message) {
            super(message);
        }
    }

    /**
     * An existing project whose graph could not be built has no discovered constraints at all. Record that in the
     * configuration so later stages stop and inspect the project instead of treating the absent versions as "nothing
     * declared". Greenfield projects are unaffected.
     */
    private void recordUnresolvedDiscovery(Path camelKitDir, String reason) {
        Path configFile = camelKitDir.resolve("config.properties");
        try {
            Properties config = new Properties();
            try (var in = Files.newInputStream(configFile)) {
                config.load(in);
            }
            if (!"existing".equals(config.getProperty("project.type"))) {
                return;
            }
            config.setProperty("project.discoveryGaps",
                    "Project discovery failed: " + reason + ". No runtime or version constraints were detected. "
                                                        + "Fix the project files and run init again, or inspect them before planning.");
            var out = new ByteArrayOutputStream();
            config.store(out, "Camel-Kit Project Configuration");
            AtomicFileWriter.write(configFile, out.toByteArray());
        } catch (Exception e) {
            // Best-effort: the warning has already been reported.
        }
    }

    private int fetchCitrusSchemas(
            Path camelKitDir, String citrusVersion, InitRequest request, List<InitWarning> warnings) {
        try {
            CitrusSchemaDownloader citrusDownloader = new CitrusSchemaDownloader(camelKitDir.resolve(".cache"));
            citrusDownloader.fetchCitrusSchemas(citrusVersion, false, request.printer()::println);
            Path citrusSchemasDir = citrusDownloader.getCitrusSchemasDir(citrusVersion);
            if (Files.exists(citrusSchemasDir)) {
                try (var paths = Files.walk(citrusSchemasDir)) {
                    return (int) paths
                            .filter(p -> p.toString().endsWith(".json"))
                            .count();
                }
            }
        } catch (Exception e) {
            reportWarning(request, warnings, "Could not fetch Citrus schemas: " + e.getMessage());
        }
        return 0;
    }

    private void reportWarning(InitRequest request, List<InitWarning> warnings, String message) {
        InitWarning warning = new InitWarning(message);
        warnings.add(warning);
        request.reporter().warning(warning);
    }

    private String updateConfigWithRuntime(
            Path dir,
            GraphBuildResult result, InitRequest request, List<InitWarning> warnings,
            Path projectRoot, Path workspaceRoot, Properties previous)
            throws Exception {
        Path configFile = dir.resolve("config.properties");
        Properties config = new Properties();

        if (Files.exists(configFile)) {
            try (var in = Files.newInputStream(configFile)) {
                config.load(in);
            }
        }

        ProjectGraph graph = result.graph();
        DistributionConfig distribution = request.distribution();
        DiscoveryResult discovery = ProjectDiscovery.discover(graph);

        boolean isExistingProject = "existing".equals(config.getProperty("project.type"));
        String runtime = discovery.runtime();

        if (isExistingProject) {
            // Existing projects: only values the project itself declares are recorded as constraints. Nothing is
            // seeded from the distribution, so an unresolved value is absent (and reported), never a default.
            if (runtime != null) {
                config.setProperty("project.runtime", normalizeRuntime(runtime));
            } else {
                config.remove("project.runtime");
            }

            if (discovery.camelVersion() != null) {
                config.setProperty("project.camelVersion", discovery.camelVersion());
                config.setProperty("project.detectedCamelVersion", discovery.camelVersion());
            } else if (!discovery.hasConflict() && !"spring-boot".equals(runtime) && !"quarkus".equals(runtime)) {
                // ERROR: Cannot proceed with undetectable version on existing project
                throw new IllegalStateException(
                        "Cannot detect Camel version from existing project. "
                                                + "Add a verified camel.version property to pom.xml. "
                                                + "Refusing to guess a version for an existing project.");
            }
            // With conflicting evidence neither value is locked; the gap below tells the user what to resolve.

            if (discovery.platformBomVersion() != null) {
                String applicationBom = ProjectDiscovery.applicationBom(graph, runtime);
                if (applicationBom != null) {
                    config.setProperty("project.applicationBom", applicationBom);
                }
                config.setProperty("project.platformBomVersion", discovery.platformBomVersion());
                config.setProperty("project.detectedPlatformBomVersion", discovery.platformBomVersion());
            }
            if (discovery.springBootVersion() != null) {
                config.setProperty("project.springBootVersion", discovery.springBootVersion());
            }

            // A POM edit can change the resolved dependency tree even when the imported platform stays the same.
            String inputs = mavenInputs(projectRoot, result);
            config.setProperty("project.mavenInputs", inputs);
            boolean sameModel = inputs.equals(previous.getProperty("project.mavenInputs"))
                    && config.getProperty("project.applicationBom") != null && !discovery.hasConflict()
                    && Objects.equals(runtime, previous.getProperty("project.runtime"))
                    && Objects.equals(config.getProperty("project.applicationBom"),
                            previous.getProperty("project.applicationBom"))
                    && Objects.equals(config.getProperty("camel.catalog.repos"),
                            previous.getProperty("camel.catalog.repos"));
            if (sameModel && discovery.camelVersion() == null) {
                copyProperty(previous, config, "project.camelVersion");
            }

            if (discovery.camelVersion() == null && !discovery.hasConflict()
                    && config.containsKey("project.applicationBom")) {
                config.setProperty("project.needsResolvedCore", "true");
            }
            if (sameModel && config.getProperty("project.springBootVersion") == null && "spring-boot".equals(runtime)) {
                copyProperty(previous, config, "project.springBootVersion");
            }

            if (!discovery.dslTypes().isEmpty()) {
                config.setProperty("project.primaryDsl", discovery.primaryDsl());
                // Record all DSL types for compatibility checks
                config.setProperty("project.dslTypes",
                        discovery.dslTypes().stream()
                                .map(Enum::name)
                                .sorted()
                                .collect(java.util.stream.Collectors.joining(",")));
            }
            config.setProperty("project.hasTests", String.valueOf(discovery.hasTests()));
            if (discovery.hasTests()) {
                // Record baseline test files for regression verification
                writeBaselineTests(dir, projectRoot, workspaceRoot);
                if (request.recordBaseline()) {
                    // Opt-in: executes the project's own build and tests
                    recordBaselineTestResults(dir, projectRoot, workspaceRoot, config);
                } else {
                    // Default: do not run project code during init; validation establishes the baseline later
                    writeBaselineStatus(dir.resolve("baseline-test-results.json"), "not_run",
                            "Baseline tests were not run during init (use --record-baseline to run them)",
                            projectRoot, workspaceRoot);
                    config.setProperty("project.baselineTestStatus", "not_run");
                }
            }
            if (!discovery.routes().isEmpty()) {
                config.setProperty("project.routeCount", String.valueOf(discovery.routes().size()));
                // Record baseline route files for regression verification
                writeBaselineRoutes(dir, discovery.routeFiles(), projectRoot, workspaceRoot);
            }

            // Interface contract files (OpenAPI, WSDL, XSD, ...) are inventoried so later stages can protect them.
            // Analysing their content is out of scope here (tracked separately in #111).
            List<String> contractFiles = findContractFiles(projectRoot);
            if (!contractFiles.isEmpty()) {
                config.setProperty("project.contractFilesCount", String.valueOf(contractFiles.size()));
                writeBaselineLines(dir.resolve("baseline-contracts.txt"),
                        fromWorkspace(workspaceRoot, projectRoot, contractFiles), workspaceRoot);
            }

            // Gaps the graph could not fill (e.g. routes defined in unsupported layouts): workflow must inspect source
            List<String> gaps = new ArrayList<>(discovery.coverageGaps());
            if (discovery.camelVersion() == null && config.containsKey("project.camelVersion")) {
                gaps.remove(ProjectDiscovery.UNRESOLVED_PLATFORM_CORE);
            }
            if (!gaps.isEmpty()) {
                config.setProperty("project.discoveryGaps", String.join(" | ", gaps));
                gaps.forEach(gap -> reportWarning(request, warnings, gap));
            }

            // Unsupported runtime/DSL combinations are reported, never silently planned around
            List<String> unsupported = discovery.unsupportedCombinationReasons();
            if (!unsupported.isEmpty()) {
                config.setProperty("project.unsupportedCombination", String.join(" ", unsupported));
                unsupported.forEach(reason -> reportWarning(request, warnings, reason));
            }

            // Record modules (for multi-module Maven projects)
            if (!discovery.modules().isEmpty()) {
                config.setProperty("project.modules", String.join(",", discovery.modules()));
                config.setProperty("project.moduleCount", String.valueOf(discovery.modules().size()));
            }

            // Record beans count (Spring, CDI, Camel beans)
            if (discovery.beansCount() > 0) {
                config.setProperty("project.beansCount", String.valueOf(discovery.beansCount()));
            }

            // Record configuration files count
            if (discovery.configFilesCount() > 0) {
                config.setProperty("project.configFilesCount", String.valueOf(discovery.configFilesCount()));
            }

            String camelVersion = config.getProperty("project.camelVersion");
            if (DiscoveryResult.isUnsupportedVersion(camelVersion)) {
                config.setProperty("project.unsupportedVersion", "true");
                config.setProperty("project.unsupportedReason",
                        "Camel 3.x is not supported. Please upgrade to Camel 4.x.");
                reportWarning(request, warnings,
                        "Camel " + camelVersion
                                                 + " is not supported. Please upgrade to Camel 4.x "
                                                 + "before adding features.");
            }

            // forage.version must track project.camelVersion
            if (camelVersion != null) {
                String forageVersion = distribution.forageVersionForCamel(camelVersion);
                if (forageVersion != null) {
                    config.setProperty("forage.version", forageVersion);
                } else {
                    config.remove("forage.version");
                }
            }
        } else {
            // For greenfield projects: use distribution defaults
            writeVersionConfig(config, distribution, runtime);
        }

        // Catalog coordinates belong to the selected platform and repositories, independently of other POM edits.
        if (runtime != null && config.getProperty("project.camelVersion") != null
                && config.getProperty("project.platformBomVersion") != null
                && List.of("project.type", "project.runtime", "project.camelVersion", "project.applicationBom",
                        "project.platformBomVersion", "project.springBootVersion", "camel.catalog.repos").stream()
                        .allMatch(key -> Objects.equals(config.getProperty(key), previous.getProperty(key)))) {
            copyProperty(previous, config, "project.catalogBom");
            copyProperty(previous, config, "project.catalogVersion");
        }
        var out = new ByteArrayOutputStream();
        config.store(out, "Camel-Kit Project Configuration");
        AtomicFileWriter.write(configFile, out.toByteArray());
        return runtime == null ? "" : runtime;
    }

    private static void copyProperty(Properties from, Properties to, String key) {
        if (from.containsKey(key)) {
            to.setProperty(key, from.getProperty(key));
        }
    }

    private static String mavenInputs(Path root, GraphBuildResult result) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        MessageDigest content = MessageDigest.getInstance("SHA-256");
        for (ParserDiagnostic parser : result.diagnostics()) {
            if ("PomParser".equals(parser.parserName())) {
                for (String file : parser.scannedFiles().stream().sorted().toList()) {
                    Path pom = root.resolve(file);
                    ConfinedPaths.requirePath(root, pom);
                    digest.update(file.getBytes(StandardCharsets.UTF_8));
                    digest.update((byte) 0);
                    digest.update(content.digest(GraphParser.readSource(pom)));
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private void writeVersionConfig(Properties config, DistributionConfig distribution, String runtime) {
        String normalizedRuntime = normalizeRuntime(runtime);
        config.setProperty("project.runtime", normalizedRuntime);
        switch (normalizedRuntime) {
            case "quarkus" -> {
                String camelVersion = distribution.camelQuarkusVersion();
                config.setProperty("project.camelVersion", camelVersion);
                config.setProperty("project.platformBomVersion", distribution.quarkusPlatformForVersion(camelVersion));
                config.remove("project.springBootVersion");
            }
            case "spring-boot" -> {
                String camelVersion = distribution.camelSpringbootVersion();
                config.setProperty("project.camelVersion", camelVersion);
                config.setProperty("project.platformBomVersion", distribution.springbootBomVersion());
                // Only spring-boot projects need the framework version (spring-boot-maven-plugin lookup).
                config.setProperty("project.springBootVersion",
                        distribution.springBootMappings().getOrDefault(camelVersion, distribution.springBootVersion()));
            }
            default -> {
                config.remove("project.springBootVersion");
                config.setProperty("project.camelVersion", distribution.camelMainVersion());
                config.setProperty("project.platformBomVersion", distribution.camelMainVersion());
            }
        }
        // forage.version must always track project.camelVersion, including after graph-based runtime rewrites.
        String forageVersion = distribution.forageVersionForCamel(config.getProperty("project.camelVersion"));
        if (forageVersion != null) {
            config.setProperty("forage.version", forageVersion);
        } else {
            config.remove("forage.version");
        }
    }

    private String normalizeRuntime(String runtime) {
        if (runtime == null || runtime.isBlank() || "camel-main".equals(runtime) || "jbang".equals(runtime)) {
            return "main";
        }
        return runtime;
    }

    /**
     * Determines if the target directory contains an existing Camel 4 project that should be enhanced (as opposed to a
     * greenfield project or a migration source like MuleSoft/BizTalk).
     *
     * @param  targetDir      the project directory
     * @param  sourcePlatform the --source-platform flag value (or null)
     * @return                true if this is an existing Camel 4 project to enhance
     */
    private boolean isExistingCamelProject(Path targetDir, String sourcePlatform) {
        // If user explicitly requested migration from another platform, treat as greenfield target
        if (sourcePlatform != null && !"auto".equals(sourcePlatform)) {
            return false;
        }

        // Must have pom.xml to be an existing Maven project
        Path pomXml = targetDir.resolve("pom.xml");
        if (!Files.exists(pomXml)) {
            return false;
        }

        // Quick heuristic: if it has MuleSoft markers, it's a migration source, not an existing Camel project
        // (Full graph analysis happens later; this is just for early project.type classification)
        try {
            String pomContent = Files.readString(pomXml);
            // Check for MuleSoft group IDs
            if (pomContent.contains("org.mule.runtime") || pomContent.contains("com.mulesoft")) {
                return false;
            }
            // Check for BizTalk project markers (no pom.xml for BizTalk, but defensive check)
            Path bizTalkProject = targetDir.resolve("project.btproj");
            if (Files.exists(bizTalkProject)) {
                return false;
            }
            // If it has Camel artifacts, it's likely an existing Camel project
            if (pomContent.contains("org.apache.camel")) {
                return true;
            }
        } catch (Exception e) {
            // If we can't read pom.xml, treat as greenfield
            return false;
        }

        // Has pom.xml but no Camel artifacts - treat as greenfield
        return false;
    }

    private String detectProjectType(ProjectGraph graph, InitRequest request, List<InitWarning> warnings) {
        var types = new ArrayList<String>();

        try {
            var registry = SkillCatalog.bundled().graphTypes();
            registry.unavailable().forEach((id, reason) -> reportWarning(request, warnings,
                    "Graph summary unavailable for provider/" + id + ": " + reason));
            var summaries = new TreeMap<Integer, List<String>>();
            registry.adapters().forEach((id, adapter) -> {
                try {
                    adapter.summarize(graph).ifPresent(summary -> summaries
                            .computeIfAbsent(adapter.summaryOrder(), order -> new ArrayList<>()).add(summary));
                } catch (RuntimeException | LinkageError e) {
                    reportWarning(request, warnings, "Graph summary failed for provider/" + id + ": " + e);
                }
            });
            summaries.values().forEach(types::addAll);
        } catch (IOException e) {
            reportWarning(request, warnings, "Could not load graph adapters: " + e);
        }

        if (!graph.findByType(NodeType.CAMEL_ROUTE).isEmpty()) {
            int routes = graph.findByType(NodeType.CAMEL_ROUTE).size();
            String camelVersion = detectCamelVersion(graph);
            String platform = detectCamelPlatform(graph);
            types.add(platform + (camelVersion != null ? " " + camelVersion : "")
                      + " (" + routes + " routes)");
        }

        if (!graph.findByType(NodeType.MAVEN_ARTIFACT).isEmpty() && types.isEmpty()) {
            types.add("Maven project");
        }

        return String.join(", ", types);
    }

    private String detectCamelVersion(ProjectGraph graph) {
        String version = RuntimeDetector.findMavenProperty(graph, "camel.version");
        if (version != null)
            return version;

        version = RuntimeDetector.findArtifactVersion(graph, "org.apache.camel", "camel-core");
        if (version != null)
            return version;

        version = RuntimeDetector.findArtifactVersion(graph, "org.apache.camel", "camel-bom");
        if (version != null)
            return version;

        for (var node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            if ("org.apache.camel".equals(node.properties().get("groupId"))) {
                String v = node.properties().get("version");
                if (v != null && !"managed".equals(v) && !"unknown".equals(v) && !v.contains("${")) {
                    return v;
                }
            }
        }

        return null;
    }

    private String detectCamelPlatform(ProjectGraph graph) {
        for (var node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String file = node.properties().get("file");
            if (file != null && file.contains("pom.xml")) {
                String groupId = node.properties().getOrDefault("groupId", "");
                if (groupId.contains("jboss.fuse") || groupId.contains("fusesource")) {
                    return "JBoss Fuse";
                }
            }
        }

        for (var node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String v = node.properties().getOrDefault("version", "");
            if (v.contains(".fuse-") || v.contains(".redhat-")) {
                return "JBoss Fuse";
            }
        }

        return "Apache Camel";
    }

    private InitResult performDryRun(InitRequest request, AgentConfig agent) throws Exception {
        List<ManagedFiles.Change> changes = preview(request);
        request.printer().println("Dry run — nothing was written");
        for (ManagedFiles.Change change : changes) {
            request.printer().println("  " + change.action() + "  " + change.path());
        }
        Path targetDir = request.targetDir();
        Path skillsDir = targetDir.resolve(agent.skillsDirectory());
        Path commandsDir = agent.generatesCommandStubs() ? targetDir.resolve(agent.commandDirectory()) : skillsDir;
        return new InitResult(
                request.projectName(), request.agentName(), agent, targetDir,
                targetDir.resolve(".camel-kit"), commandsDir, skillsDir, request.resolvedCitrusVersion(), 0,
                MAVEN_WRAPPER_VERSION, null, List.of(), List.of(),
                changes.stream().filter(change -> change.action() == ManagedFiles.Action.PRESERVE).toList());
    }

    /**
     * Records the baseline test result by running the project's own tests once. Only called when the user opted in with
     * {@code --record-baseline}. The status is one of {@code passed}, {@code failed}, {@code timeout} or
     * {@code not_run}; a project that has no Maven wrapper, or whose run cannot start, is recorded as {@code not_run}
     * with the reason so validation can establish the baseline itself.
     *
     * @param camelKitDir .camel-kit directory
     * @param projectRoot project root directory
     * @param config      config properties to update
     */
    private void recordBaselineTestResults(
            Path camelKitDir, Path projectRoot, Path workspaceRoot, java.util.Properties config) {
        // A selected module rarely carries its own wrapper; the reactor that builds it does. Falling back to the
        // enclosing one and selecting the module is what a developer would run by hand, and it is the difference
        // between a recorded baseline and "Maven wrapper not found" for every nested migration.
        Path wrapperDir = wrapperDirectory(projectRoot, workspaceRoot);
        Path baselineResultsFile = camelKitDir.resolve("baseline-test-results.json");

        if (wrapperDir == null) {
            writeBaselineStatus(baselineResultsFile, "not_run", "Maven wrapper not found", projectRoot,
                    workspaceRoot);
            config.setProperty("project.baselineTestStatus", "not_run");
            return;
        }

        Path output = null;
        try {
            wrapperDir.resolve("mvnw").toFile().setExecutable(true);
            // Send output to a file so the child can never block on a full pipe buffer
            output = Files.createTempFile("camel-kit-baseline-", ".log");
            // Capture the timestamp before starting the test process so we can reject stale reports.
            Instant testStartTime = Instant.now();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BASELINE_TEST_TIMEOUT_SECONDS);
            List<String> command = baselineTestCommand(wrapperDir, projectRoot);
            if (Thread.currentThread().isInterrupted()) {
                // Cancelled while deciding the command — asking the wrapper its version can take a download.
                // Starting a test build now would outlive the request that asked for it.
                writeBaselineStatus(baselineResultsFile, "not_run", "Baseline capture was cancelled", projectRoot,
                        workspaceRoot);
                config.setProperty("project.baselineTestStatus", "not_run");
                return;
            }
            int exitCode = runBaselineCommand(command, wrapperDir, output, deadline);
            int selector = command.indexOf("-pl");
            if (exitCode > 0 && selector >= 0) {
                String module = command.get(selector + 1);
                // Maven decides which profiles are active, including profiles selected by the project's wrapper.
                // A rejected selector stops Maven before the lifecycle starts, so it is safe to run the module once.
                if (rejectedProjectSelection(output, module)) {
                    testStartTime = Instant.now();
                    exitCode = runBaselineCommand(standaloneTestCommand(module), wrapperDir, output, deadline);
                }
            }
            if (exitCode < 0) {
                writeBaselineStatus(baselineResultsFile, "timeout",
                        "Tests timed out after " + BASELINE_TEST_TIMEOUT_SECONDS + " seconds", projectRoot,
                        workspaceRoot);
                config.setProperty("project.baselineTestStatus", "timeout");
                return;
            }

            // Per-test outcomes and the revision they belong to: validation compares test identities, never totals.
            // Only collect reports from this invocation; stale reports are rejected.
            // Reports are discovered under the selected module only, but named as the initialized workspace reads
            // them back: validation re-runs the tests from there and compares [module:]class#method.
            var collectionResult = BaselineTestResults.collect(projectRoot, workspaceRoot, testStartTime);
            var tests = collectionResult.outcomes();

            // No fresh reports means the tests did not run: nothing was there to test, the build broke before
            // Surefire, or Maven rejected the invocation itself. None of that is evidence that the project's own
            // tests fail, so the baseline records that the evidence is unavailable and validation establishes it.
            if (tests.isEmpty()) {
                writeBaselineStatus(baselineResultsFile, "not_run", exitCode == 0
                        ? "Tests did not run (no reports were produced despite successful Maven exit)"
                        : "Tests did not run (Maven exited " + exitCode + " before any report was produced)",
                        projectRoot, workspaceRoot);
                config.setProperty("project.baselineTestStatus", "not_run");
                return;
            }

            String status = exitCode == 0 ? "passed" : "failed";
            String reason = exitCode == 0
                    ? "All tests passed"
                    : "Tests had failures (baseline state)";
            if (!collectionResult.complete()) {
                reason += "; " + collectionResult.failedReportCount() + " report(s) could not be parsed"
                          + " (incomplete evidence, validation will report UNVERIFIED)";
            }
            writeBaselineFile(workspaceRoot, baselineResultsFile,
                    BaselineTestResults.toJson(status, reason, sourceRevision(projectRoot),
                            sourceTreeDirty(projectRoot), collectionResult.complete(), tests));
            config.setProperty("project.baselineTestStatus", status);
        } catch (Exception e) {
            writeBaselineStatus(baselineResultsFile, "not_run", "Could not execute tests: " + e.getMessage(),
                    projectRoot, workspaceRoot);
            config.setProperty("project.baselineTestStatus", "not_run");
        } finally {
            if (output != null) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException ignored) {
                    // temp file cleanup only
                }
            }
        }
    }

    /** Returns the wrapper exit code, or -1 when the baseline time budget expires. */
    private static int runBaselineCommand(List<String> command, Path directory, Path output, long deadline)
            throws IOException, InterruptedException {
        if (deadline - System.nanoTime() <= 0) {
            return -1;
        }
        Process process = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        if (process.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
            return process.exitValue();
        }
        process.destroyForcibly();
        return -1;
    }

    private static boolean rejectedProjectSelection(Path output, String module) throws IOException {
        String diagnostic = "[ERROR] Could not find the selected project in the reactor: " + module;
        try (var reader
                = new BufferedReader(new InputStreamReader(Files.newInputStream(output), StandardCharsets.UTF_8))) {
            // Look at Maven's first error. A nested build can emit the same message later in a test failure.
            return reader.lines().filter(line -> line.startsWith("[ERROR] ")).findFirst()
                    .map(line -> line.equals(diagnostic) || line.startsWith(diagnostic + " -> [Help ")
                            || line.stripTrailing().equals("[ERROR] " + diagnostic + " @"))
                    .orElse(false);
        }
    }

    /** Git HEAD of the project, or {@code unknown} when it is not a Git work tree. Read-only. */
    private String sourceRevision(Path projectRoot) {
        return runGit(projectRoot, "rev-parse", "HEAD").map(String::trim).filter(v -> !v.isEmpty()).orElse("unknown");
    }

    /**
     * True when a tracked file has uncommitted changes, or when that cannot be determined. Untracked files are ignored
     * on purpose: init's own output (.camel-kit, agent skills, AGENTS.md) is untracked at this point and must not make
     * every baseline look dirty.
     */
    private boolean sourceTreeDirty(Path projectRoot) {
        return runGit(projectRoot, "status", "--porcelain", "--untracked-files=no")
                .map(out -> !out.isBlank()).orElse(true);
    }

    /**
     * The command that reads Git metadata. Package-private and overridable only so a test can stand a controlled Git in
     * its place and watch whether it is started at all; nothing outside this package can see it, and production always
     * answers plain {@code git}.
     */
    List<String> gitCommand(Path projectRoot, String... args) {
        List<String> command = new ArrayList<>(List.of("git", "-C", projectRoot.toString()));
        command.addAll(List.of(args));
        return command;
    }

    java.util.Optional<String> runGit(Path projectRoot, String... args) {
        if (Thread.currentThread().isInterrupted()) {
            // Cancelled. Starting Git here would wait on a thread that is already interrupted: waitFor throws
            // at once and the interrupt goes with it, so the caller would carry on believing it was never
            // cancelled, and the child would be left behind. The unknown-revision fallback is the answer.
            return java.util.Optional.empty();
        }
        Path output = null;
        Process process = null;
        try {
            output = Files.createTempFile("camel-kit-git-", ".out");
            process = new ProcessBuilder(gitCommand(projectRoot, args))
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile())
                    .start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return java.util.Optional.empty();
            }
            return process.exitValue() == 0
                    ? java.util.Optional.of(Files.readString(output))
                    : java.util.Optional.empty();
        } catch (InterruptedException e) {
            // Cancelled while Git was already running: waitFor cleared the flag on its way out, so put it back
            // and take the child with it rather than leaving it running behind the request that is ending.
            if (process != null) {
                process.destroyForcibly();
            }
            Thread.currentThread().interrupt();
            return java.util.Optional.empty();
        } catch (Exception e) {
            return java.util.Optional.empty();
        } finally {
            if (output != null) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException ignored) {
                    // temp file cleanup only
                }
            }
        }
    }

    /**
     * Writes a baseline status that has no per-test outcomes ({@code not_run} or {@code timeout}). It carries the same
     * fields as a full baseline, with an empty test list, so validation never has to special-case it.
     */
    private void writeBaselineStatus(
            Path file, String status, String reason, Path projectRoot, Path workspaceRoot) {
        try {
            // Error statuses (not_run, timeout) have no collection, so complete=true (no parse failures)
            writeBaselineFile(workspaceRoot, file,
                    BaselineTestResults.toJson(status, reason, sourceRevision(projectRoot),
                            sourceTreeDirty(projectRoot), true, java.util.Map.of()));
        } catch (Exception e) {
            // Best-effort - ignore write failures
        }
    }

    private void writeBaselineTests(Path camelKitDir, Path projectRoot, Path workspaceRoot) {
        try {
            Path testDir = projectRoot.resolve("src/test/java");
            if (!Files.isDirectory(testDir)) {
                return;
            }

            List<String> testFiles = new java.util.ArrayList<>();
            try (var paths = Files.walk(testDir)) {
                paths.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith("Test.java")
                                || p.toString().endsWith("Tests.java")
                                || p.toString().endsWith("IT.java"))
                        .forEach(p -> {
                            try {
                                testFiles.add(testDir.relativize(p).toString());
                            } catch (IllegalArgumentException e) {
                                // Skip if cannot relativize
                            }
                        });
            }

            if (!testFiles.isEmpty()) {
                Path baselineFile = camelKitDir.resolve("baseline-tests.txt");
                writeBaselineFile(
                        workspaceRoot, baselineFile, inventoryText(testFiles.stream().sorted().toList()));
            }
        } catch (Exception e) {
            // Non-fatal - baseline recording is best-effort
        }
    }

    /**
     * Write baseline route inventory for existing projects to enable regression verification. Records the route source
     * files discovered so that validation can distinguish pre-existing routes from newly added capabilities.
     *
     * @param camelKitDir .camel-kit directory
     * @param routeFiles  unique route source files from discovery
     * @param projectRoot project root directory for relativizing absolute paths
     */
    private void writeBaselineRoutes(
            Path camelKitDir, List<String> routeFiles, Path projectRoot, Path workspaceRoot) {
        try {
            Path baselineFile = camelKitDir.resolve("baseline-routes.txt");
            List<String> relativePaths = routeFiles.stream()
                    .map(r -> {
                        Path routePath = Path.of(r);
                        if (routePath.isAbsolute()) {
                            try {
                                return projectRoot.relativize(routePath).toString();
                            } catch (IllegalArgumentException e) {
                                return r; // Cannot relativize, use as-is
                            }
                        }
                        return r;
                    })
                    .sorted()
                    .toList();
            writeBaselineFile(workspaceRoot, baselineFile,
                    inventoryText(fromWorkspace(workspaceRoot, projectRoot, relativePaths)));
        } catch (Exception e) {
            // Non-fatal - baseline recording is best-effort
        }
    }

    private static final java.util.regex.Pattern CONTRACT_FILE = java.util.regex.Pattern.compile(
            "(?i)(.*\\.(wsdl|xsd|proto|avsc))|((openapi|swagger|asyncapi)[^/]*\\.(ya?ml|json))");
    private static final java.util.Set<String> SKIPPED_DIRECTORIES
            = java.util.Set.of("target", "node_modules", ".git", ".camel-kit", "build");

    /**
     * Lists interface contract files (OpenAPI/Swagger/AsyncAPI documents, WSDL, XSD, protobuf, Avro schemas) relative
     * to the project root, sorted. Build output and tooling directories are skipped.
     */
    /** The nearest directory from the selected module up to the workspace that carries a Maven wrapper. */
    private static Path wrapperDirectory(Path projectRoot, Path workspaceRoot) {
        Path workspace = workspaceRoot.toAbsolutePath().normalize();
        Path current = projectRoot.toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("mvnw"))) {
                return current;
            }
            if (current.equals(workspace)) {
                return null;
            }
            current = current.getParent();
            if (current != null && !current.startsWith(workspace)) {
                return null;
            }
        }
        return null;
    }

    /**
     * Run the module's own tests. When the wrapper belongs to an enclosing reactor that aggregates the module, the
     * module is selected by its path with {@code -am}, so the siblings it depends on are built rather than resolved
     * from a repository. A project that merely lives below that wrapper is built from its own POM instead: {@code -pl}
     * only names projects in the reactor, and Maven rejects the invocation before any test runs.
     */
    private static List<String> baselineTestCommand(Path wrapperDir, Path projectRoot) {
        Path wrapper = wrapperDir.toAbsolutePath().normalize();
        Path scanned = projectRoot.toAbsolutePath().normalize();
        if (wrapper.equals(scanned)) {
            return List.of("./mvnw", "test", "-B", "-q");
        }
        String relative = wrapper.relativize(scanned).toString().replace('\\', '/');
        if (!mayBeReactorMember(wrapper, scanned)) {
            return standaloneTestCommand(relative);
        }
        return List.of("./mvnw", "test", "-B", "-q", "-pl", relative, "-am");
    }

    private static List<String> standaloneTestCommand(String module) {
        return List.of("./mvnw", "-f", module + "/pom.xml", "test", "-B", "-q");
    }

    /**
     * Let the wrapper resolve membership when a module declaration depends on Maven properties. The build the wrapper
     * runs may define those properties for itself in {@code .mvn/maven.config}, and how that file is read depends on
     * the wrapper's own Maven version. When its distribution does not name that version, the candidate readings are
     * compared: agreement needs no decision, and on disagreement the wrapper itself is asked what it is. Only a wrapper
     * that cannot answer leaves Kit to choose, and then it chooses the reading that invents no override, because either
     * guess loses somebody a baseline the wrapper itself would have produced.
     */
    private static boolean mayBeReactorMember(Path wrapperDir, Path modulePath) {
        List<MavenConfigSyntax> candidates = configSyntaxCandidates(wrapperDir);
        boolean member = aggregatesModule(wrapperDir, modulePath, configuredProperties(wrapperDir, candidates.get(0)));
        for (MavenConfigSyntax syntax : candidates.subList(1, candidates.size())) {
            if (aggregatesModule(wrapperDir, modulePath, configuredProperties(wrapperDir, syntax)) != member) {
                // The readings disagree, and either answer is wrong for somebody: selecting a module the reactor
                // does not have costs a standalone application its baseline when an unrelated module is missing,
                // because Maven stops there before it can report an unknown selector and the standalone retry
                // never runs. Ask the wrapper what it is — that succeeds even in a partial checkout.
                return aggregatesModule(wrapperDir, modulePath,
                        configuredProperties(wrapperDir, syntaxReportedByWrapper(wrapperDir)
                                // A wrapper that cannot even state its version is unlikely to build anything, so
                                // prefer the reading that invents no override.
                                .orElse(MavenConfigSyntax.ARGUMENT_PER_LINE_WITH_COMMENTS)));
            }
        }
        return member;
    }

    /** The banner a wrapper normally prints: {@code Apache Maven 3.10.2 (...)}. */
    private static final java.util.regex.Pattern REPORTED_MAVEN_BANNER
            = java.util.regex.Pattern.compile("Apache Maven (\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    /**
     * What a quiet wrapper prints instead: the whole line is the version. A project whose {@code maven.config} carries
     * {@code -q} gets exactly that from its own {@code --version}, and it is still the answer.
     */
    private static final java.util.regex.Pattern REPORTED_MAVEN_VERSION_ONLY
            = java.util.regex.Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:-[\\w.]+)?");

    /** A wrapper that has to download its distribution first still has to answer within this budget. */
    private static final long WRAPPER_VERSION_TIMEOUT_SECONDS = 300;

    /**
     * Asks the wrapper for its own version. Read-only: {@code --version} builds nothing and reads no reactor, and it
     * answers even in a checkout that is missing a module. {@link ProcessRunner} stops the probe and its children on
     * timeout or interruption and preserves the interrupt, so a cancelled init leaves no Maven behind and never goes on
     * to start a test build.
     */
    private static Optional<MavenConfigSyntax> syntaxReportedByWrapper(Path wrapperDir) {
        if (!Files.isRegularFile(wrapperDir.resolve("mvnw"))) {
            return Optional.empty();
        }
        ProcessRunner.Result probe = ProcessRunner.run(
                wrapperDir, Duration.ofSeconds(WRAPPER_VERSION_TIMEOUT_SECONDS), "./mvnw", "--version");
        if (!probe.succeeded()) {
            return Optional.empty();
        }
        for (String line : probe.output().split("\\R")) {
            var banner = REPORTED_MAVEN_BANNER.matcher(line);
            if (banner.find()) {
                return Optional.of(syntaxOf(versionOf(banner)));
            }
            // Only a line that is nothing but a version: a stray number elsewhere in the output is not an answer.
            var bare = REPORTED_MAVEN_VERSION_ONLY.matcher(line.strip());
            if (bare.matches()) {
                return Optional.of(syntaxOf(versionOf(bare)));
            }
        }
        return Optional.empty();
    }

    /** Whether the reactor the wrapper builds, read with these overrides, reaches the module. */
    private static boolean aggregatesModule(Path wrapperDir, Path modulePath, Properties overrides) {
        var pending = new ArrayDeque<Path>();
        var visited = new HashSet<Path>();
        pending.add(wrapperDir.resolve("pom.xml"));
        while (!pending.isEmpty() && visited.size() < MAX_REACTOR_POMS) {
            Path pom = pending.poll();
            if (!visited.add(pom) || !Files.isRegularFile(pom)) {
                continue;
            }
            Path directory = pom.getParent();
            if (directory == null) {
                continue;
            }
            if (directory.equals(modulePath)) {
                return true;
            }
            for (String module : aggregatedModules(pom, overrides)) {
                if (module != null && module.contains("${")) {
                    return true;
                }
                if (module == null || module.isBlank() || Path.of(module).isAbsolute()) {
                    continue;
                }
                Path candidate = directory.resolve(module).normalize();
                pending.add(Files.isDirectory(candidate) ? candidate.resolve("pom.xml") : candidate);
            }
        }
        return false;
    }

    /**
     * The modules a POM aggregates, or nothing when it cannot be read; an unreadable POM selects no project. A
     * declaration written as a property reference is interpolated the way the declaring POM resolves it, so a property
     * naming some other module does not make every project look like a possible reactor member. One that is still
     * unresolved afterwards is returned as written, and only that case is left for Maven to settle.
     */
    private static List<String> aggregatedModules(Path pom, Properties overrides) {
        Model model = readPom(pom);
        if (model == null) {
            return List.of();
        }
        List<String> modules = new ArrayList<>(model.getModules());
        model.getProfiles().forEach(profile -> modules.addAll(profile.getModules()));
        Properties properties = declaredProperties(pom, overrides);
        return modules.stream()
                .map(module -> module == null ? null : MavenProperties.interpolate(module, properties::getProperty))
                .toList();
    }

    /**
     * The properties the declaring POM resolves its own module paths with: the overrides the build supplies on the
     * command line, its own, those of a profile marked {@code activeByDefault}, and the same from every local parent it
     * declares, nearest declaration winning.
     */
    private static Properties declaredProperties(Path pom, Properties overrides) {
        Properties properties = new Properties();
        properties.putAll(overrides);
        Path file = pom;
        var visited = new HashSet<Path>();
        while (file != null && visited.size() < MAX_REACTOR_POMS && visited.add(file)) {
            Model model = readPom(file);
            if (model == null) {
                return properties;
            }
            // Reverse declaration order: when two default-active profiles set the same property, the last one
            // is what Maven leaves in the effective POM, and this walk keeps the first value it is given.
            for (var profile : model.getProfiles().reversed()) {
                if (profile.getActivation() != null && profile.getActivation().isActiveByDefault()) {
                    profile.getProperties().forEach(properties::putIfAbsent);
                }
            }
            model.getProperties().forEach(properties::putIfAbsent);
            file = declaredParentPom(file, model.getParent());
        }
        return properties;
    }

    /** A project's own Maven configuration is small; anything larger is not a hand-written argument list. */
    private static final long MAX_MAVEN_CONFIG_BYTES = 64 * 1024;

    /**
     * How a wrapper's Maven reads {@code .mvn/maven.config}. Two boundaries, not one: 3.9.0 gave each line its own
     * argument, and 3.9.3 then made a line beginning with {@code #} a comment. Between them a {@code #} line is an
     * ordinary argument, which a preceding {@code --define} consumes as its definition.
     */
    private enum MavenConfigSyntax {
        WHITESPACE_SEPARATED,
        ARGUMENT_PER_LINE,
        ARGUMENT_PER_LINE_WITH_COMMENTS
    }

    /**
     * The {@code -Dkey=value} definitions a project supplies to its own build in {@code .mvn/maven.config}. Maven reads
     * that file for every invocation of the wrapper, so a module path the project overrides there is the one the
     * wrapper would build — and the one membership has to be judged by. A file that is missing, oversized or unreadable
     * simply contributes nothing.
     * <p>
     * The file is read the way the project's own wrapper reads it, because the override that decides membership is the
     * one that build would see. From 3.9.0 each line is one argument, taken verbatim: an empty line is nothing, a value
     * keeps any spaces inside it so a directory named {@code reporting team} survives, and {@code -D} or
     * {@code --define} may stand alone with its definition on the line below. From 3.9.3 a line beginning with
     * {@code #} is a comment. Before 3.9.0 the whole file is split on whitespace, so the example inside a "comment"
     * really is an override and a value really does stop at its first space.
     */
    private static Properties configuredProperties(Path wrapperDir, MavenConfigSyntax syntax) {
        Properties properties = new Properties();
        Path config = wrapperDir.resolve(".mvn/maven.config");
        try {
            if (!Files.isRegularFile(config) || Files.size(config) > MAX_MAVEN_CONFIG_BYTES) {
                return properties;
            }
            List<String> arguments = new ArrayList<>();
            // Maven reads the file with a line reader, so only a carriage return or newline ends an entry. Splitting
            // on every Unicode line break would cut a comment in half at a U+2028 and apply the rest of it.
            for (String line : Files.readAllLines(config, StandardCharsets.UTF_8)) {
                if (syntax == MavenConfigSyntax.WHITESPACE_SEPARATED) {
                    Collections.addAll(arguments, line.split("\\s+"));
                } else if (syntax == MavenConfigSyntax.ARGUMENT_PER_LINE || !line.startsWith("#")) {
                    // Maven does not trim an entry: an indented one is rejected rather than honoured, so a line
                    // that does not itself begin with the option is not a definition this build would see.
                    arguments.add(line);
                }
            }
            boolean awaitingDefinition = false;
            for (String entry : arguments) {
                // Maven removes a pair of double quotes wrapping a whole argument before it decides what the
                // argument is, so "-Dapp.dir=reporting team" is the same option as -Dapp.dir=reporting team.
                String argument = unquoted(entry);
                if (argument.isEmpty()) {
                    continue;
                }
                if (awaitingDefinition) {
                    // Whatever follows is the definition, dash and all: -my.property=true is a property Maven
                    // accepts. A leading dash cannot tell a valid name from an option Maven would refuse, so a
                    // file Maven refuses is left for Maven to refuse — it reports the parse error and no test runs.
                    awaitingDefinition = false;
                    define(properties, argument);
                } else if (argument.equals("-D") || argument.equals("--define")) {
                    awaitingDefinition = true;
                } else if (argument.startsWith("-D")) {
                    define(properties, argument.substring(2));
                } else if (argument.startsWith("--define=")) {
                    define(properties, argument.substring("--define=".length()));
                }
            }
        } catch (Exception e) {
            return new Properties();
        }
        return properties;
    }

    /**
     * Maven gave each line of {@code maven.config} its own argument from 3.9.0, and made {@code #} a comment in 3.9.3.
     */
    private static final int[] ARGUMENT_PER_LINE_SINCE = {3, 9, 0};
    private static final int[] COMMENTS_SINCE = {3, 9, 3};

    /**
     * The version of a wrapper distribution archive such as {@code apache-maven-3.10.2-bin.zip}. Only the archive name
     * is matched, and only when it is the name Apache publishes: a mirror is free to call the file anything, and a
     * directory in the URL may carry a version of its own that is not the one being downloaded.
     */
    private static final java.util.regex.Pattern WRAPPER_DISTRIBUTION_VERSION
            = java.util.regex.Pattern
                    .compile("^apache-maven-(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:-\\w+)?-bin\\.(?:zip|tar\\.gz)$");

    /**
     * The readings of {@code maven.config} that the wrapper might use. A declared Apache distribution names its version
     * and so gives exactly one. Anything else — a mirror that renamed the archive, a wrapper that declares no
     * distribution at all — gives every reading that could change the answer, because guessing one would either invent
     * an override the build never sees or drop one it does.
     */
    private static List<MavenConfigSyntax> configSyntaxCandidates(Path wrapperDir) {
        Path declaration = wrapperDir.resolve(".mvn/wrapper/maven-wrapper.properties");
        try {
            if (!Files.isRegularFile(declaration) || Files.size(declaration) > MAX_MAVEN_CONFIG_BYTES) {
                return List.of(MavenConfigSyntax.values());
            }
            Properties wrapper = new Properties();
            try (var declared = Files.newBufferedReader(declaration, StandardCharsets.UTF_8)) {
                wrapper.load(declared);
            }
            String url = wrapper.getProperty("distributionUrl", "");
            String archive = url.substring(url.lastIndexOf('/') + 1);
            var version = WRAPPER_DISTRIBUTION_VERSION.matcher(archive);
            if (!version.matches()) {
                return List.of(MavenConfigSyntax.values());
            }
            return List.of(syntaxOf(versionOf(version)));
        } catch (Exception e) {
            return List.of(MavenConfigSyntax.values());
        }
    }

    /** The reading a Maven of this version uses. */
    private static MavenConfigSyntax syntaxOf(int[] version) {
        if (isBefore(version, ARGUMENT_PER_LINE_SINCE)) {
            return MavenConfigSyntax.WHITESPACE_SEPARATED;
        }
        return isBefore(version, COMMENTS_SINCE)
                ? MavenConfigSyntax.ARGUMENT_PER_LINE
                : MavenConfigSyntax.ARGUMENT_PER_LINE_WITH_COMMENTS;
    }

    /** The three parts a version matcher captured, with an absent patch read as zero. */
    private static int[] versionOf(java.util.regex.Matcher version) {
        return new int[]{
                Integer.parseInt(version.group(1)),
                Integer.parseInt(version.group(2)),
                version.group(3) == null ? 0 : Integer.parseInt(version.group(3))
        };
    }

    /** Whether a three-part version precedes another. */
    private static boolean isBefore(int[] version, int[] boundary) {
        for (int part = 0; part < boundary.length; part++) {
            if (version[part] != boundary[part]) {
                return version[part] < boundary[part];
            }
        }
        return false;
    }

    /**
     * A value with the pair of double quotes that wraps the whole of it removed, as Maven's command line removes it.
     */
    private static String unquoted(String value) {
        return value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1)
                : value;
    }

    /**
     * Records one definition the way Maven's command line records it: outer double quotes a project wrote around it are
     * not part of it, the name is trimmed, the value is kept exactly — so {@code reporting team} keeps its space — and
     * a name given no value is {@code true}.
     */
    private static void define(Properties properties, String definition) {
        String declared = unquoted(definition);
        int equals = declared.indexOf('=');
        String name = (equals < 0 ? declared : declared.substring(0, equals)).trim();
        if (!name.isEmpty()) {
            properties.setProperty(name, equals < 0 ? "true" : declared.substring(equals + 1));
        }
    }

    /** The POM a parent declaration points at, defaulting to {@code ../pom.xml} as the Maven model does. */
    private static Path declaredParentPom(Path pom, org.apache.maven.model.Parent parent) {
        if (parent == null) {
            return null;
        }
        String relative = parent.getRelativePath();
        if (relative == null || relative.isBlank()) {
            return null;
        }
        Path declared = Path.of(relative);
        if (declared.isAbsolute()) {
            return null;
        }
        Path candidate = pom.resolveSibling(declared).normalize();
        return Files.isDirectory(candidate) ? candidate.resolve("pom.xml") : candidate;
    }

    /** One POM read as Maven's model, or null when it is missing or cannot be parsed. */
    private static Model readPom(Path pom) {
        try (var reader = Files.newBufferedReader(pom, StandardCharsets.UTF_8)) {
            return new MavenXpp3Reader().read(reader);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Inventory entries as the workspace reads them back. The scan is rooted at the module the graph was scoped to, but
     * validation resolves these paths against the initialized workspace, so a module-relative entry would name a file
     * that is not there and a change to it would go unnoticed.
     */
    private static List<String> fromWorkspace(Path workspaceRoot, Path projectRoot, List<String> entries) {
        Path workspace = workspaceRoot.toAbsolutePath().normalize();
        Path scanned = projectRoot.toAbsolutePath().normalize();
        if (!scanned.startsWith(workspace) || scanned.equals(workspace)) {
            return entries;
        }
        String prefix = workspace.relativize(scanned).toString().replace('\\', '/');
        return entries.stream().map(entry -> prefix + "/" + entry).toList();
    }

    private List<String> findContractFiles(Path projectRoot) {
        try (var paths = Files.walk(projectRoot)) {
            return paths.filter(Files::isRegularFile)
                    .map(projectRoot::relativize)
                    .filter(rel -> {
                        for (Path segment : rel.getParent() == null ? List.<Path>of() : rel.getParent()) {
                            if (SKIPPED_DIRECTORIES.contains(segment.toString())) {
                                return false;
                            }
                        }
                        return CONTRACT_FILE.matcher(rel.getFileName().toString()).matches();
                    })
                    .map(rel -> rel.toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        } catch (Exception e) {
            // Non-fatal - baseline recording is best-effort
            return List.of();
        }
    }

    /**
     * Writes one recorded-baseline file. Every baseline output goes through here so it is confined below the project
     * root (no symbolic-link redirection) and replaced atomically (a hard link to an outside file is never written
     * through).
     */
    /**
     * The confinement root is the initialized workspace, not the directory being scanned. For a migration the two
     * differ: the inventory describes a nested module while the file itself always belongs to the workspace.
     */
    private void writeBaselineFile(Path workspaceRoot, Path file, String content) throws IOException {
        org.apache.camel.kit.util.ConfinedPaths.requirePath(workspaceRoot, file);
        AtomicFileWriter.write(file, content);
    }

    /**
     * One record per line, every line (including the last) terminated by a line feed, so shell consumers such as
     * {@code while read} see the final entry. An empty inventory is an empty file.
     */
    static String inventoryText(List<String> lines) {
        return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
    }

    private void writeBaselineLines(Path file, List<String> lines, Path workspaceRoot) {
        try {
            writeBaselineFile(workspaceRoot, file, inventoryText(lines));
        } catch (Exception e) {
            // Non-fatal - baseline recording is best-effort
        }
    }
}
