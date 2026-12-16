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
package org.apache.camel.kit.command.graph;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.apache.camel.kit.command.CliCommand;
import org.apache.camel.kit.command.KitOptionParser;
import org.apache.camel.kit.command.PathConverter;
import org.apache.camel.kit.graph.GraphBuildResult;
import org.apache.camel.kit.graph.GraphSerializer;
import org.apache.camel.kit.graph.ParserDiagnostic;
import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.packs.MigrationPack;
import org.apache.camel.kit.packs.MigrationPackRegistry;
import org.apache.camel.kit.packs.MigrationPackSelector;
import org.apache.camel.kit.workflow.MigrationParsers;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionVisibility;

@CommandDefinition(name = "generate", description = "Generate or rebuild the project graph from source files")
public class GraphGenerateCommand extends CliCommand {
    @FunctionalInterface
    public interface CatalogSupplier {
        org.apache.camel.kit.workflow.SkillCatalog get() throws java.io.IOException;
    }

    private final CatalogSupplier catalogSupplier;

    public GraphGenerateCommand() {
        this(MigrationParsers::catalogForAvailablePacks);
    }

    public GraphGenerateCommand(CatalogSupplier catalogSupplier) {
        this.catalogSupplier = catalogSupplier;
    }

    @Option(parser = KitOptionParser.class, name = "output", shortName = 'o',
            defaultValue = ".camel-kit/project-graph.json",
            converter = PathConverter.class)
    Path output;
    @Option(parser = KitOptionParser.class, name = "project-dir", defaultValue = ".",
            visibility = OptionVisibility.HIDDEN,
            converter = PathConverter.class)
    Path projectDir;
    @Option(parser = KitOptionParser.class, name = "require-parser",
            description = "Require the named migration parser provider in this distribution")
    String requiredParser;
    @Option(parser = KitOptionParser.class, name = "source-platform",
            description = "Select one migration source pack (auto, mule, biztalk, camel-upgrade, fuse)")
    String sourcePlatform;

    @Override
    public Integer call() {
        try {
            Path root = projectDir.toAbsolutePath().normalize();
            Path projectRoot = root;
            PrintWriter err = this.err;
            var availableCatalog = catalogSupplier.get();
            var availablePackIds = MigrationParsers.availablePackIds(availableCatalog);
            MigrationPackSelector selector = new MigrationPackSelector(
                    MigrationPackRegistry.getAllPacks().stream()
                            .filter(pack -> availablePackIds.contains(pack.packId())).toList());
            Properties workspaceConfig = readWorkspaceConfig(root);
            boolean explicitPack = sourcePlatform != null && !sourcePlatform.isBlank();
            String savedPack = workspaceConfig.getProperty("project.sourcePlatform");
            String savedPath = workspaceConfig.getProperty("project.sourcePath");
            boolean reuseSavedScope = !explicitPack && savedPack != null && !savedPack.isBlank()
                    && !"auto".equalsIgnoreCase(savedPack) && savedPath != null && !savedPath.isBlank();

            GraphBuildResult result;
            MigrationPack selected;
            if (reuseSavedScope) {
                selected = selector.selectPack(new ProjectGraph(), savedPack)
                        .orElseThrow(() -> new IOException(
                                "Saved migration source platform '" + savedPack
                                                           + "' is unavailable in this distribution"));
                Path workspaceRoot = root;
                root = configuredScope(root, workspaceConfig);
                // Resolve the module's Maven metadata the way init did, against the workspace rather than the
                // narrowed scope, so regenerating a graph cannot change an inherited scope or version.
                result = MigrationParsers.newGraphBuilder(availableCatalog, requiredParser, selected.packId())
                        .withMavenResolutionRoot(workspaceRoot)
                        .buildWithDiagnostics(root);
                if (!reportDiagnostics(result, err)) {
                    err.flush();
                    return 1;
                }
            } else {
                GraphBuildResult discovery = MigrationParsers.newGraphBuilder(availableCatalog, requiredParser)
                        .buildWithDiagnostics(root);
                if (!reportDiagnostics(discovery, err)) {
                    err.flush();
                    return 1;
                }
                // An explicit option wins. A family saved by an earlier Kit version (without a saved directory) is
                // still the user's choice; only its directory has to be inferred from the discovery graph.
                boolean savedFamily = savedPack != null && !savedPack.isBlank() && !"auto".equalsIgnoreCase(savedPack);
                String requestedPack = explicitPack ? sourcePlatform : savedFamily ? savedPack : "auto";
                var selection = selector.selectPack(discovery.graph(), requestedPack);
                if (!"auto".equalsIgnoreCase(requestedPack) && selection.isEmpty()) {
                    err.println("Error: Unknown migration source platform '" + requestedPack + "'. Available: "
                                + availablePackIds);
                    err.flush();
                    return 1;
                }
                if (selection.isEmpty() && selector.isMixedProject(discovery.graph())) {
                    err.println("Multiple migration sources detected. Choose one with --source-platform:");
                    for (var candidate : selector.getDetectionResults(discovery.graph(), root)) {
                        err.println("  " + candidate.packId + " (" + candidate.sourcePath + ")");
                    }
                    err.flush();
                    return 1;
                }
                result = discovery;
                selected = selection.orElse(null);
                if (selected != null) {
                    var sourcePaths = selected.detectSourcePaths(discovery.graph());
                    if (sourcePaths.size() > 1) {
                        err.println("Error: Several " + selected.packId() + " application modules were detected: "
                                    + sourcePaths + ". Run graph generate from the single module you want to migrate.");
                        err.flush();
                        return 1;
                    }
                    Path detectedPath = sourcePaths.stream().findFirst()
                            .or(() -> selected.detectSourcePath(discovery.graph())).orElse(null);
                    if (detectedPath == null && selected.sourcePathRequired(discovery.graph())) {
                        err.println("Error: No application module for migration source " + selected.packId()
                                    + " could be identified. Choose a source directory and rerun graph generate.");
                        err.flush();
                        return 1;
                    }
                    if (detectedPath == null) {
                        detectedPath = Path.of(".");
                    }
                    Path scope = java.util.Optional.of(detectedPath).map(root::resolve).map(Path::normalize)
                            .filter(Files::isDirectory).orElse(root);
                    result = MigrationParsers.newGraphBuilder(availableCatalog, requiredParser, selected.packId())
                            .withMavenResolutionRoot(root)
                            .buildWithDiagnostics(scope);
                    if (!reportDiagnostics(result, err)) {
                        err.flush();
                        return 1;
                    }
                    root = scope;
                }
            }
            if (result.graph().nodeCount() == 0) {
                err.println("Warning: No source files found");
                err.flush();
            }
            Path outPath = output.isAbsolute() ? output : projectRoot.resolve(output);
            Files.createDirectories(outPath.getParent());
            GraphSerializer.write(result.graph(), outPath, root.toString());
            err.println("Graph built: " + result.graph().nodeCount() + " nodes, "
                        + result.graph().edgeCount() + " edges");
            err.println("Written to: " + outPath);
            err.flush();
            return 0;
        } catch (Exception e) {
            this.err.println("Error: " + e.getMessage());
            this.err.flush();
            return 1;
        }
    }

    private static boolean reportDiagnostics(GraphBuildResult result, PrintWriter err) {
        for (ParserDiagnostic diagnostic : result.warningDiagnostics()) {
            err.println("Warning: " + diagnostic.summary());
        }
        if (result.successful()) {
            return true;
        }
        for (ParserDiagnostic diagnostic : result.failedDiagnostics()) {
            err.println("Error: " + diagnostic.summary());
        }
        return false;
    }

    private static Properties readWorkspaceConfig(Path root) {
        Properties properties = new Properties();
        Path config = root.resolve(".camel-kit/config.properties");
        if (Files.isRegularFile(config)) {
            try (var input = Files.newInputStream(config)) {
                properties.load(input);
            } catch (Exception ignored) {
                // A malformed workspace config does not prevent explicit graph generation.
            }
        }
        return properties;
    }

    private static Path configuredScope(Path root, Properties config) throws IOException {
        String sourcePath = config.getProperty("project.sourcePath");
        if (sourcePath == null || sourcePath.isBlank()) {
            return root;
        }
        Path scope = root.resolve(sourcePath).normalize();
        if (!scope.startsWith(root) || !Files.isDirectory(scope)) {
            throw new IOException(
                    "The saved migration source directory '" + sourcePath
                                  + "' is missing or outside the workspace. Supply a new --source-platform selection to rebuild the graph.");
        }
        return scope;
    }
}
