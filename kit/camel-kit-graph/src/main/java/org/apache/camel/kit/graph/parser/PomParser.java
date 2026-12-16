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
package org.apache.camel.kit.graph.parser;

import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.model.*;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;

public class PomParser implements GraphParser {

    /** Context POMs are a handful of ancestors; a chain longer than this is not an inheritance chain. */
    private static final int MAX_CONTEXT_POMS = 64;

    private Path mavenResolutionRoot;

    /**
     * Let Maven resolution read the POMs between the scan root and an enclosing directory the caller has already
     * authorized. A migration narrows the graph to one module, but that module's inherited properties, dependency
     * management and scopes are declared above it, so a scan of the module alone resolves them differently from the
     * reactor. Those ancestors are context only: no node, edge or provenance is emitted for them, so a sibling's routes
     * stay out of the graph either way.
     *
     * @param root the enclosing directory, typically the initialized workspace; null to read nothing above the scan
     */
    public PomParser withMavenResolutionRoot(Path root) {
        this.mavenResolutionRoot = root;
        return this;
    }

    @Override
    public void parse(Path projectRoot, ProjectGraph graph) {
        parseFiles(projectRoot, scannedFilePaths(projectRoot, GraphParser.projectFiles(projectRoot)), graph);
    }

    @Override
    public List<String> scannedFiles(Path projectRoot) {
        return GraphParser.findFiles(projectRoot, file -> file.getFileName().toString().equals("pom.xml"));
    }

    @Override
    public List<Path> scannedFilePaths(Path projectRoot, List<Path> projectFiles) {
        return GraphParser.findFilePaths(projectRoot, projectFiles,
                file -> file.getFileName().toString().equals("pom.xml"));
    }

    @Override
    public void parseFiles(Path projectRoot, List<Path> files, ProjectGraph graph) {
        GraphParser.requireSafeFiles(projectRoot, files);
        Map<Path, Model> models = new LinkedHashMap<>();
        for (Path file : files) {
            Model model;
            try (Reader input = new StringReader(new String(GraphParser.readSource(file), StandardCharsets.UTF_8))) {
                model = new MavenXpp3Reader().read(input);
            } catch (Exception e) {
                throw new IllegalArgumentException("Failed to parse POM: " + file, e);
            }
            var parent = model.getParent();
            if (parent != null && (parent.getGroupId() == null || parent.getArtifactId() == null
                    || parent.getVersion() == null)) {
                throw new IllegalArgumentException(
                        "Failed to parse POM: " + file
                                                   + " (Maven parent requires groupId, artifactId and version)");
            }
            models.put(file.toAbsolutePath().normalize(), model);
        }
        Workspace resolution = new Workspace(withAncestorContext(projectRoot, models));
        models.forEach(
                (file, model) -> parsePom(file, projectRoot.toAbsolutePath().normalize(), graph, model, resolution));
    }

    /**
     * The scanned POMs plus the reactor around them, up to the configured resolution root: the enclosing directories'
     * own POMs, the parents those declare, and the modules they aggregate. Only {@code pom.xml} files are read, each
     * checked against the same confinement the scan uses.
     */
    private Map<Path, Model> withAncestorContext(Path projectRoot, Map<Path, Model> scanned) {
        if (mavenResolutionRoot == null) {
            return scanned;
        }
        Path resolutionRoot = mavenResolutionRoot.toAbsolutePath().normalize();
        Path scanRoot = projectRoot.toAbsolutePath().normalize();
        if (!scanRoot.startsWith(resolutionRoot) || scanRoot.equals(resolutionRoot)) {
            return scanned;
        }
        Map<Path, Model> candidates = new LinkedHashMap<>(scanned);
        List<Path> enclosing = enclosingPoms(scanRoot, resolutionRoot);
        int budget = scanned.size() + MAX_CONTEXT_POMS;
        var pending = new ArrayDeque<>(scanned.keySet());
        for (Path pom : enclosing) {
            addContext(candidates, pending, resolutionRoot, pom, budget);
        }

        Workspace workspace = new Workspace(candidates);
        Map<Path, List<Path>> modulesByPom = new LinkedHashMap<>();
        while (!pending.isEmpty()) {
            Path file = pending.remove();
            // Load the declared parent chain before interpolating this aggregator's module paths.
            Path ancestor = file;
            Set<Path> visited = new HashSet<>();
            while (ancestor != null && candidates.containsKey(ancestor) && visited.add(ancestor)) {
                ancestor = parentPomCandidate(ancestor, candidates.get(ancestor).getParent());
                addContext(candidates, pending, resolutionRoot, ancestor, budget);
            }
            Model model = candidates.get(file);
            List<Path> modules = modulePoms(file, model, modelProperties(file, model, workspace));
            modulesByPom.put(file, modules);
            for (Path module : modules) {
                addContext(candidates, pending, resolutionRoot, module, budget);
            }
        }

        // A build contributes siblings only if its own module declarations reach the selected POM. The aggregator
        // need not enclose it: a POM may name a parent in a sibling directory that aggregates both of them, and
        // Maven builds that reactor all the same. Inheritance stays independent — a project that belongs to no
        // reactor here still reads the parent it declares.
        Set<Path> members = new LinkedHashSet<>(scanned.keySet());
        for (Path pom : List.copyOf(candidates.keySet())) {
            Set<Path> reactor = new LinkedHashSet<>();
            pending.add(pom);
            while (!pending.isEmpty()) {
                Path member = pending.remove();
                if (candidates.containsKey(member) && reactor.add(member)) {
                    pending.addAll(modulesByPom.getOrDefault(member, List.of()));
                }
            }
            if (reactor.contains(scanRoot.resolve("pom.xml"))) {
                members.addAll(reactor);
            }
        }
        Map<Path, Model> resolution = new LinkedHashMap<>();
        for (Path member : members) {
            Path file = member;
            while (file != null && !resolution.containsKey(file)) {
                Model model = candidates.get(file);
                resolution.put(file, model);
                file = localParentFile(file, model, workspace, workspace.inheritedProperties(file));
            }
        }
        return resolution;
    }

    private static void addContext(
            Map<Path, Model> candidates, ArrayDeque<Path> pending, Path root, Path file, int budget) {
        if (file == null || candidates.containsKey(file) || candidates.size() >= budget) {
            return;
        }
        Model model = contextModel(root, file);
        if (model != null) {
            candidates.put(file, model);
            pending.add(file);
        }
    }

    /**
     * The {@code pom.xml} of every directory from the one above the scanned module up to and including the resolution
     * root. These are candidates only; a directory that has no POM simply contributes nothing.
     */
    private static List<Path> enclosingPoms(Path scanRoot, Path resolutionRoot) {
        List<Path> poms = new ArrayList<>();
        Path current = scanRoot.getParent();
        while (current != null && current.startsWith(resolutionRoot)) {
            poms.add(current.resolve("pom.xml"));
            if (current.equals(resolutionRoot)) {
                break;
            }
            current = current.getParent();
        }
        return poms;
    }

    /** Module declarations from this POM and its default profiles, interpolated in the declaring model. */
    private static List<Path> modulePoms(Path file, Model model, Properties properties) {
        List<Path> related = new ArrayList<>();
        // A scoped graph uses the reactor described by the POM's defaults. Profile modules use the same
        // resolution root and context budget as unconditional modules.
        List<String> modules = new ArrayList<>(model.getModules());
        for (var profile : model.getProfiles()) {
            if (profile.getActivation() != null && profile.getActivation().isActiveByDefault()) {
                properties.putAll(profile.getProperties());
                modules.addAll(profile.getModules());
            }
        }
        for (String module : modules) {
            module = resolveProperty(module, properties);
            if (module == null || module.isBlank() || module.contains("${")) {
                continue;
            }
            Path declared = Path.of(module);
            if (declared.isAbsolute()) {
                continue;
            }
            Path candidate = file.resolveSibling(declared).normalize();
            related.add(Files.isDirectory(candidate) ? candidate.resolve("pom.xml").normalize() : candidate);
        }
        return related;
    }

    /**
     * Where Maven looks on disk for a declared parent. An absent {@code <relativePath>} means its default of
     * {@code ../pom.xml}; an explicitly empty one means the parent is only in a repository, so nothing local is read. A
     * directory is completed with {@code pom.xml}, and an absolute path is refused because it would leave the workspace
     * being parsed. Whether the file found there really is that parent is checked by the caller.
     */
    private static Path parentPomCandidate(Path file, org.apache.maven.model.Parent parent) {
        if (parent == null || parent.getRelativePath() == null || parent.getRelativePath().isBlank()) {
            return null;
        }
        Path relative = Path.of(parent.getRelativePath());
        if (relative.isAbsolute()) {
            return null;
        }
        Path candidate = file.resolveSibling(relative).normalize();
        return Files.isDirectory(candidate) ? candidate.resolve("pom.xml").normalize() : candidate;
    }

    /** A POM read purely as resolution context, or null when it is missing or not safe to read. */
    private static Model contextModel(Path resolutionRoot, Path file) {
        try {
            if (!Files.isRegularFile(file) || !"pom.xml".equals(file.getFileName().toString())) {
                return null;
            }
            GraphParser.requireSafeFiles(resolutionRoot, List.of(file));
            try (Reader input = new StringReader(new String(GraphParser.readSource(file), StandardCharsets.UTF_8))) {
                return new MavenXpp3Reader().read(input);
            }
        } catch (Exception e) {
            // Context is an optimization over scanning the whole workspace: a POM that cannot be read here simply
            // leaves resolution where it was, rather than failing a build of the module the user asked for.
            return null;
        }
    }

    /**
     * The context Maven interpolates a POM in: the properties it inherits, plus the built-in project coordinates. The
     * coordinates are set last and override a declaration of the same name, because in Maven the model wins, and they
     * are resolved against the inherited properties alone so that resolving them cannot depend on themselves.
     */
    private static Properties modelProperties(Path file, Model model, Workspace models) {
        Properties properties = models.inheritedProperties(file);
        properties.setProperty("project.groupId", effectiveGroupId(model, properties));
        if (model.getArtifactId() != null) {
            properties.setProperty("project.artifactId", model.getArtifactId());
        }
        properties.setProperty("project.version", effectiveVersion(model, properties));
        return properties;
    }

    private static String effectiveGroupId(Model model, Properties properties) {
        String groupId = model.getGroupId() != null
                ? model.getGroupId()
                : (model.getParent() != null ? model.getParent().getGroupId() : "unknown");
        return resolveProperty(groupId, properties);
    }

    private static String effectiveVersion(Model model, Properties properties) {
        String version = model.getVersion() != null
                ? model.getVersion()
                : (model.getParent() != null ? model.getParent().getVersion() : "unknown");
        return resolveProperty(version, properties);
    }

    /**
     * One parse's view of the workspace: the POMs available for resolution, plus the derivations that depend only on
     * them. Both are pure functions of those POMs and are asked for repeatedly — the coordinate index once per BOM
     * import to be matched, the inherited properties once per level of every parent walk — so each is computed once.
     */
    private static final class Workspace {

        private final Map<Path, Model> models;
        private final Map<Path, Properties> inherited = new LinkedHashMap<>();
        private Map<String, Path> byCoordinate;

        Workspace(Map<Path, Model> models) {
            this.models = models;
        }

        Model get(Path file) {
            return models.get(file);
        }

        boolean containsKey(Path file) {
            return models.containsKey(file);
        }

        /** A caller may add the built-in coordinates to these, so each gets its own copy of the cached value. */
        Properties inheritedProperties(Path file) {
            Properties cached = inherited.computeIfAbsent(file, key -> walkInheritedProperties(key, this));
            Properties copy = new Properties();
            copy.putAll(cached);
            return copy;
        }

        /** Every POM in this workspace, under the coordinates another POM would import it by. */
        Map<String, Path> pomsByCoordinate() {
            if (byCoordinate == null) {
                Map<String, Path> index = new LinkedHashMap<>();
                models.forEach((file, model) -> {
                    Properties properties = inheritedProperties(file);
                    index.putIfAbsent(effectiveGroupId(model, properties) + ":" + model.getArtifactId() + ":"
                                      + effectiveVersion(model, properties),
                            file);
                });
                byCoordinate = index;
            }
            return byCoordinate;
        }
    }

    // Follow only matching parents already included in the workspace scan. Siblings do not share properties.
    private static Properties walkInheritedProperties(Path file, Workspace models) {
        Properties properties = new Properties();
        var visited = new HashSet<Path>();
        Model model = models.get(file);
        while (model != null && visited.add(file)) {
            // Maven applies a default-active profile's properties over the POM's own, and a child's over its
            // parent's. The walk is child-first and keeps the first value it sees, so profiles go in first —
            // and in reverse declaration order, because the last profile to set a property is the one Maven
            // leaves in the effective POM.
            for (var profile : model.getProfiles().reversed()) {
                if (profile.getActivation() != null && profile.getActivation().isActiveByDefault()) {
                    profile.getProperties().forEach(properties::putIfAbsent);
                }
            }
            model.getProperties().forEach(properties::putIfAbsent);
            var parent = model.getParent();
            Path parentFile = parentPomCandidate(file, parent);
            if (parentFile == null) {
                break;
            }
            file = parentFile;
            model = models.get(file);
            if (model != null) {
                String group = model.getGroupId() == null && model.getParent() != null
                        ? model.getParent().getGroupId() : model.getGroupId();
                String version = model.getVersion() == null && model.getParent() != null
                        ? model.getParent().getVersion() : model.getVersion();
                if (!parent.getGroupId().equals(group) || !parent.getArtifactId().equals(model.getArtifactId())
                        || !parent.getVersion().equals(version)) {
                    break;
                }
            }
        }
        return properties;
    }

    private void parsePom(Path pomFile, Path projectRoot, ProjectGraph graph, Model model, Workspace models) {
        try {
            Properties properties = modelProperties(pomFile, model, models);
            String groupId = properties.getProperty("project.groupId");
            String artifactId = model.getArtifactId();
            String version = properties.getProperty("project.version");

            // POM provenance uses the same relative name as every other parser, so consumers that build a path from
            // the project root (migration source selection, Maven ancestry lookups) match it on every platform.
            String pomRelative = GraphParser.relativeFileName(projectRoot, pomFile);
            String projectNodeId = "maven:" + groupId + ":" + artifactId;
            if (graph.hasNode(projectNodeId)) {
                var existing = graph.getNode(projectNodeId);
                String existingFile = existing == null ? null : existing.properties().get("file");
                if (existingFile != null && existingFile.endsWith("pom.xml") && !existingFile.equals(pomRelative)) {
                    projectNodeId += ":" + pomRelative;
                }
            }
            graph.addNode(new GraphNode(
                    projectNodeId, NodeType.MAVEN_ARTIFACT,
                    Map.of("groupId", groupId,
                            "artifactId", artifactId,
                            "version", version,
                            "packaging", model.getPackaging() == null ? "jar" : model.getPackaging(),
                            "file", pomRelative)));

            // Store Maven properties as CONFIG_PROPERTY nodes (for version detection)
            if (model.getProperties() != null) {
                for (String propName : model.getProperties().stringPropertyNames()) {
                    String propValue = model.getProperties().getProperty(propName);
                    String propNodeId = "maven-property:" + propName;
                    graph.addNode(new GraphNode(
                            propNodeId, NodeType.CONFIG_PROPERTY,
                            Map.of("name", propName, "value", propValue, "file", pomRelative)));
                    // The node above is keyed by name alone, so in a reactor the modules collapse into one and only
                    // the last parsed survives. Record the declaration per POM as well, so a consumer can rebuild the
                    // properties in effect for one module. The name is carried as "property" because "name" marks a
                    // project-wide Camel property that version evidence reads.
                    graph.addNode(new GraphNode(
                            "maven-module-property:" + pomRelative + ":" + propName, NodeType.CONFIG_PROPERTY,
                            Map.of("kind", "module-property", "property", propName, "value", propValue,
                                    "file", pomRelative)));
                }
            }

            // Version evidence from the parent and from dependencyManagement (imported BOMs). These carry the platform
            // version (Spring Boot, Quarkus platform, Camel BOM) that dependencies without a version rely on. They are
            // recorded with module provenance in their IDs to prevent cross-module overwriting. Versions are resolved
            // against the declaring POM's own properties to prevent cross-module property collision.
            if (model.getParent() != null) {
                String rawParentVersion = model.getParent().getVersion();
                String parentVersion = resolveProperty(rawParentVersion, properties);
                // Include module provenance in node ID to preserve per-module parent versions
                graph.addNode(new GraphNode(
                        "maven-parent:" + pomRelative + ":" + model.getParent().getGroupId() + ":"
                                            + model.getParent().getArtifactId(),
                        NodeType.CONFIG_PROPERTY,
                        withVersionExpression(
                                Map.of("kind", "parent",
                                        "groupId", model.getParent().getGroupId(),
                                        "artifactId", model.getParent().getArtifactId(),
                                        "version", parentVersion != null ? parentVersion : "unknown",
                                        "file", pomRelative),
                                rawParentVersion)));
            }
            DependencyManagement management = model.getDependencyManagement();
            if (management != null) {
                for (Dependency managed : management.getDependencies()) {
                    String rawVersion = managed.getVersion();
                    String resolvedVersion = rawVersion != null ? resolveProperty(rawVersion, properties) : "managed";
                    // Include module provenance in node ID to preserve per-module managed versions
                    graph.addNode(new GraphNode(
                            "maven-managed:" + pomRelative + ":" + managed.getGroupId() + ":" + managed.getArtifactId(),
                            NodeType.CONFIG_PROPERTY,
                            withVersionExpression(
                                    Map.of("kind", "managed",
                                            "groupId", resolveProperty(managed.getGroupId(), properties),
                                            "artifactId", resolveProperty(managed.getArtifactId(), properties),
                                            "version", resolvedVersion,
                                            "scope", managed.getScope() != null ? managed.getScope() : "compile",
                                            "type", managed.getType() != null ? managed.getType() : "jar",
                                            "file", pomRelative),
                                    rawVersion)));
                }
            }

            recordCamelVersionEvidence(model, pomFile, pomRelative, graph, properties, models);

            for (Dependency dep : model.getDependencies()) {
                // Consumers match these coordinates against literal group and artifact IDs, so record what the
                // dependency resolves to rather than the expression it was written as.
                String depGroup = resolveProperty(dep.getGroupId(), properties);
                String depArtifact = resolveProperty(dep.getArtifactId(), properties);
                String depId = "maven:" + depGroup + ":" + depArtifact;
                // The version is interpolated for the same reason the coordinates are: a consumer compares it, and
                // the expression it was written as compares equal to nothing. A dependency that states no version
                // keeps the "managed" marker, which every consumer already reads as "this POM did not pin it".
                String depVersion = dep.getVersion() != null
                        ? resolveProperty(dep.getVersion(), properties) : "managed";
                String scope = effectiveScope(pomFile, model, dep, depGroup, depArtifact, properties, models);

                // In a reactor a dependency often names a module that was parsed already. That module's node carries
                // the POM path and packaging that migration source selection reads, and this one carries neither, so
                // keep the richer node rather than replacing it. The edge below records the relationship either way.
                var occupant = graph.getNode(depId);
                boolean module = occupant != null
                        && occupant.properties().getOrDefault("file", "").endsWith("pom.xml");
                if (!module) {
                    graph.addNode(new GraphNode(
                            depId, NodeType.MAVEN_ARTIFACT,
                            Map.of("groupId", depGroup,
                                    "artifactId", depArtifact,
                                    "version", depVersion,
                                    "scope", scope)));
                }

                // The scope belongs on the edge: it describes how this POM depends on the artifact, not the
                // artifact itself. A dependency on a reactor module shares that module's own node, which
                // describes the module, so the node alone cannot carry a consumer's scope.
                graph.addEdge(new GraphEdge(
                        projectNodeId, depId,
                        EdgeType.DEPENDS_ON, Map.of("scope", scope)));
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse POM: " + pomFile, e);
        }
    }

    /**
     * The graph keys properties and artifacts by name, so in a reactor the declarations of several modules collapse
     * into one node and only the last survives. Camel version declarations are therefore also recorded once per POM
     * under {@code maven-camel-version:<pom>:<source>}, with the property references resolved against that POM's own
     * properties. Discovery uses them to notice modules that disagree.
     */
    private void recordCamelVersionEvidence(
            Model model, Path pomFile, String pomRelative, ProjectGraph graph, Properties properties,
            Workspace models) {
        // Record the effective inherited property for each application POM. The child property is inserted before its
        // parent properties by inheritedProperties(), so an explicit child override takes precedence.
        String camelVersionProperty = properties.getProperty("camel.version");
        addCamelVersionEvidence(graph, pomRelative, "property camel.version", camelVersionProperty, properties);
        for (Dependency dep : model.getDependencies()) {
            // A dependency may name itself through properties. Resolve its coordinates in the declaring POM's
            // context first: the group decides whether this is Camel at all, and the artifact is half the key
            // that dependency management is matched on, so comparing the raw text misreads both.
            String group = resolveProperty(dep.getGroupId(), properties);
            String artifact = resolveProperty(dep.getArtifactId(), properties);
            if ("org.apache.camel".equals(group) || "org.apache.camel.springboot".equals(group)) {
                String version = dep.getVersion();
                if (version == null || version.isBlank()) {
                    version = managedCamelDependencyVersion(pomFile, model, dep, group, artifact, properties, models);
                }
                String kind = "org.apache.camel.springboot".equals(group)
                        ? "camel-starter-version-evidence" : "camel-version-evidence";
                addCamelVersionEvidence(graph, pomRelative, "dependency " + artifact, version, properties, kind);
            }
        }
    }

    /**
     * Resolve a Camel dependency's version from the local Maven inheritance chain and imported Camel BOMs.
     * <p>
     * Maven assembles inheritance before it imports dependency management, and its importer keeps the management keys
     * that are already present. A version managed directly anywhere in the parent chain therefore wins over a BOM
     * imported further down, so the whole chain is searched for a direct declaration before any imported BOM is
     * considered. Within each pass the nearest declaration wins, as Maven's own override order does.
     */
    private static String managedCamelDependencyVersion(
            Path pomFile, Model model, Dependency dependency, String group, String artifact, Properties properties,
            Workspace models) {
        String directlyManaged = searchManagementChain(pomFile, model, properties, models,
                managed -> managesSameArtifact(dependency, group, artifact, managed, properties));
        if (directlyManaged != null) {
            return directlyManaged;
        }
        return searchManagementChain(pomFile, model, properties, models,
                managed -> "import".equals(managed.getScope())
                        && isCamelBomForDependency(group,
                                resolveProperty(managed.getGroupId(), properties),
                                resolveProperty(managed.getArtifactId(), properties)));
    }

    /**
     * Whether a managed entry pins the artifact the dependency asks for. Maven keys dependency management on
     * {@code groupId:artifactId:type:classifier}, so a parent that manages the {@code tests} classifier or a
     * {@code test-jar} of the same coordinates says nothing about the ordinary application JAR. Both sides are compared
     * after interpolation, because either may name itself through properties.
     */
    private static boolean managesSameArtifact(
            Dependency dependency, String group, String artifact, Dependency managed, Properties properties) {
        return managesArtifact(
                new ManagementKey(
                        group, artifact, artifactType(dependency, properties),
                        artifactClassifier(dependency, properties)),
                managed, properties);
    }

    /** Whether a managed entry declares this key, with its own coordinates read in the POM that declares it. */
    private static boolean managesArtifact(ManagementKey key, Dependency managed, Properties properties) {
        return key.group().equals(resolveProperty(managed.getGroupId(), properties))
                && key.artifact().equals(resolveProperty(managed.getArtifactId(), properties))
                && key.type().equals(artifactType(managed, properties))
                && key.classifier().equals(artifactClassifier(managed, properties));
    }

    private static String artifactType(Dependency dependency, Properties properties) {
        String type = resolveProperty(dependency.getType(), properties);
        return type == null || type.isBlank() ? "jar" : type;
    }

    private static String artifactClassifier(Dependency dependency, Properties properties) {
        String classifier = resolveProperty(dependency.getClassifier(), properties);
        return classifier == null ? "" : classifier;
    }

    /** The key Maven matches a dependency against dependency management on. */
    private record ManagementKey(String group, String artifact, String type, String classifier) {
    }

    /**
     * The scope Maven gives this dependency. A declared scope may name itself through a property, and an omitted one is
     * supplied by the matching managed declaration before Maven's {@code compile} default applies. An expression
     * nothing in the workspace defines is not a scope, so it falls through rather than reaching the graph verbatim.
     */
    private static String effectiveScope(
            Path pomFile, Model model, Dependency dependency, String group, String artifact, Properties properties,
            Workspace models) {
        String declared = resolveProperty(dependency.getScope(), properties);
        if (isUsableScope(declared)) {
            return declared;
        }
        ManagementKey key = new ManagementKey(
                group, artifact, artifactType(dependency, properties), artifactClassifier(dependency, properties));
        String managed = nearestManagedScope(pomFile, model, key, properties, models, new HashSet<>());
        return managed != null ? managed : "compile";
    }

    /**
     * The scope the declaration that wins for this management key supplies, or null when nothing declares the key.
     * Unlike a version, a scope is not filled in from further up: Maven keeps the nearest declaration of a key, so a
     * child that redeclares it without a scope gets the {@code compile} default rather than its parent's scope. A child
     * that leaves the key alone still inherits it. Imports are consulted only once the whole inheritance chain has
     * nothing, because Maven assembles inheritance first and an import fills only keys that are still unset.
     */
    private static String nearestManagedScope(
            Path pomFile, Model model, ManagementKey key, Properties properties, Workspace models,
            Set<Path> visitedBoms) {
        List<Dependency> imports = new ArrayList<>();
        Path currentFile = pomFile;
        Model currentModel = model;
        var visited = new HashSet<Path>();
        while (currentModel != null && visited.add(currentFile)) {
            DependencyManagement management = currentModel.getDependencyManagement();
            if (management != null) {
                for (Dependency managed : management.getDependencies()) {
                    if ("import".equals(resolveProperty(managed.getScope(), properties))
                            && "pom".equals(artifactType(managed, properties))) {
                        imports.add(managed);
                    } else if (managesArtifact(key, managed, properties)) {
                        String scope = resolveProperty(managed.getScope(), properties);
                        return isUsableScope(scope) ? scope : "compile";
                    }
                }
            }
            Path parentFile = localParentFile(
                    currentFile, currentModel, models, models.inheritedProperties(currentFile));
            if (parentFile == null) {
                break;
            }
            currentFile = parentFile;
            currentModel = models.get(parentFile);
        }
        return importedManagedScope(imports, key, properties, models, visitedBoms);
    }

    /**
     * The scope an imported BOM supplies, for the BOMs that were scanned in this workspace. An external BOM is not
     * resolved here, so a scope only it declares stays unknown and the caller applies Maven's default.
     */
    private static String importedManagedScope(
            List<Dependency> imports, ManagementKey key, Properties properties, Workspace models,
            Set<Path> visitedBoms) {
        if (imports.isEmpty()) {
            return null;
        }
        Map<String, Path> workspacePoms = models.pomsByCoordinate();
        for (Dependency imported : imports) {
            Path bomFile = workspacePoms.get(
                    resolveProperty(imported.getGroupId(), properties) + ":"
                                             + resolveProperty(imported.getArtifactId(), properties) + ":"
                                             + resolveProperty(imported.getVersion(), properties));
            Model bom = bomFile == null ? null : models.get(bomFile);
            if (bom == null || !visitedBoms.add(bomFile)) {
                continue;
            }
            // A BOM has its own property context and may itself inherit or import, so it is read as a POM in its
            // own right rather than against the properties of whoever imported it.
            String scope = nearestManagedScope(
                    bomFile, bom, key, modelProperties(bomFile, bom, models), models, visitedBoms);
            if (scope != null) {
                return scope;
            }
        }
        return null;
    }

    /** Maven's {@code compile} default applies to anything blank or still holding an unresolved reference. */
    private static boolean isUsableScope(String scope) {
        return scope != null && !scope.isBlank() && !scope.contains("${");
    }

    /**
     * The nearest resolved version declared by a matching managed dependency along the local parent chain. Unlike a
     * scope, a version a nearer declaration leaves out is filled in from further up, which is how Maven merges the two
     * declarations of one management key.
     */
    private static String searchManagementChain(
            Path pomFile, Model model, Properties properties, Workspace models,
            java.util.function.Predicate<Dependency> matches) {
        Path currentFile = pomFile;
        Model currentModel = model;
        var visited = new HashSet<Path>();
        while (currentModel != null && visited.add(currentFile)) {
            DependencyManagement management = currentModel.getDependencyManagement();
            if (management != null) {
                for (Dependency managed : management.getDependencies()) {
                    if (!matches.test(managed)) {
                        continue;
                    }
                    String version = resolveProperty(managed.getVersion(), properties);
                    if (version != null && !version.isBlank() && !version.contains("${")) {
                        return version;
                    }
                }
            }
            Properties currentProperties = models.inheritedProperties(currentFile);
            Path parentFile = localParentFile(currentFile, currentModel, models, currentProperties);
            if (parentFile == null) {
                break;
            }
            currentFile = parentFile;
            currentModel = models.get(parentFile);
        }
        return null;
    }

    /**
     * Whether a recognized Camel BOM manages the group the dependency belongs to. A BOM only supplies the version of
     * the coordinates it actually declares: {@code camel-bom} manages Camel core artifacts, and the upstream and vendor
     * {@code camel-spring-boot-bom} manage the Spring Boot starters. Several Camel BOMs are commonly imported side by
     * side at slightly different versions, so inferring a version from whichever BOM was imported first would disagree
     * with Maven and make the import order significant.
     */
    private static boolean isCamelBomForDependency(String dependencyGroup, String bomGroup, String bomArtifact) {
        if ("org.apache.camel".equals(bomGroup) && "camel-bom".equals(bomArtifact)) {
            return "org.apache.camel".equals(dependencyGroup);
        }
        if ("camel-spring-boot-bom".equals(bomArtifact)
                && ("org.apache.camel.springboot".equals(bomGroup)
                        || "com.redhat.camel.springboot.platform".equals(bomGroup))) {
            return "org.apache.camel.springboot".equals(dependencyGroup);
        }
        return false;
    }

    /**
     * Keeps the declared version expression next to the version resolved against the declaring POM's own properties. A
     * module that inherits the declaration may override the referenced property, so consumers that read an ancestor's
     * declaration re-resolve the expression in the selected module's property context.
     */
    private static Map<String, String> withVersionExpression(Map<String, String> fields, String rawVersion) {
        if (rawVersion == null || !rawVersion.contains("${")) {
            return fields;
        }
        Map<String, String> withExpression = new LinkedHashMap<>(fields);
        withExpression.put("versionExpression", rawVersion);
        return Map.copyOf(withExpression);
    }

    private static Path localParentFile(Path file, Model model, Workspace models, Properties properties) {
        var parent = model.getParent();
        Path parentFile = parentPomCandidate(file, parent);
        if (parentFile == null) {
            return null;
        }
        Model parentModel = models.get(parentFile);
        if (parentModel == null) {
            return null;
        }
        Properties parentProperties = models.inheritedProperties(parentFile);
        String group = resolveProperty(parentModel.getGroupId() == null && parentModel.getParent() != null
                ? parentModel.getParent().getGroupId() : parentModel.getGroupId(), parentProperties);
        String version = resolveProperty(parentModel.getVersion() == null && parentModel.getParent() != null
                ? parentModel.getParent().getVersion() : parentModel.getVersion(), parentProperties);
        String parentGroup = resolveProperty(parent.getGroupId(), properties);
        String parentVersion = resolveProperty(parent.getVersion(), properties);
        if (!java.util.Objects.equals(parentGroup, group)
                || !java.util.Objects.equals(parent.getArtifactId(), parentModel.getArtifactId())
                || !java.util.Objects.equals(parentVersion, version)) {
            return null;
        }
        return parentFile;
    }

    private void addCamelVersionEvidence(
            ProjectGraph graph, String pomRelative, String source, String rawVersion, Properties properties) {
        addCamelVersionEvidence(graph, pomRelative, source, rawVersion, properties, "camel-version-evidence");
    }

    private void addCamelVersionEvidence(
            ProjectGraph graph, String pomRelative, String source, String rawVersion, Properties properties,
            String kind) {
        String version = resolveProperty(rawVersion, properties);
        if (version == null || version.isBlank() || version.contains("${") || "managed".equals(version)) {
            return;
        }
        graph.addNode(new GraphNode(
                "maven-camel-version:" + pomRelative + ":" + source, NodeType.CONFIG_PROPERTY,
                Map.of("kind", kind, "version", version, "source", source, "file", pomRelative)));
    }

    /**
     * Interpolate {@code ${property}} references against the declaring POM's properties. A value whose expansion runs
     * away is kept as declared, which leaves it unresolved for the consumers that test for it.
     */
    private static String resolveProperty(String value, Properties properties) {
        String interpolated = MavenProperties.interpolate(value, properties::getProperty);
        return interpolated != null ? interpolated : value;
    }
}
