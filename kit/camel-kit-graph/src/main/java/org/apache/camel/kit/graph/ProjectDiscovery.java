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
package org.apache.camel.kit.graph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.camel.kit.graph.model.EdgeType;
import org.apache.camel.kit.graph.model.GraphEdge;
import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

/**
 * Discovers detailed information about an existing Camel project.
 */
public final class ProjectDiscovery {

    public static final String UNRESOLVED_PLATFORM_CORE = "Read the selected module's Maven dependency tree "
                                                          + "for org.apache.camel:camel-core-engine and record the resolved project.camelVersion before planning.";

    private ProjectDiscovery() {
    }

    /**
     * Discovers comprehensive project details from the graph.
     *
     * @param  graph the project graph
     * @return       discovery result with project metadata
     */
    public static DiscoveryResult discover(ProjectGraph graph) {
        // Runtime: every candidate with its evidence. More than one candidate is a conflict, never a silent pick.
        Map<String, Set<String>> runtimeEvidence = detectRuntimeEvidence(graph);
        Set<String> detectedRuntimes = new TreeSet<>(runtimeEvidence.keySet());
        String runtime = detectedRuntimes.isEmpty() ? "main"
                : detectedRuntimes.size() == 1 ? detectedRuntimes.iterator().next() : null;

        // Camel version: every candidate with its source. Several different versions is a conflict.
        Map<String, Set<String>> versionEvidence = detectCamelVersionEvidence(graph);
        Set<String> allCamelVersions = new TreeSet<>(versionEvidence.keySet());
        String camelVersion = allCamelVersions.size() == 1 ? allCamelVersions.iterator().next() : null;

        String platformBomVersion = runtime == null ? null : detectPlatformBomVersion(graph, runtime);
        String springBootVersion = "spring-boot".equals(runtime) ? detectSpringBootVersion(graph) : null;
        Set<DslType> dslTypes = detectDslTypes(graph);
        List<String> routes = detectRoutes(graph);
        List<String> routeFiles = detectRouteFiles(graph);
        boolean hasTests = detectTests(graph);
        List<String> modules = detectModules(graph);
        int beansCount = detectBeansCount(graph);
        int configFilesCount = detectConfigFilesCount(graph);

        return new DiscoveryResult(
                runtime,
                camelVersion,
                platformBomVersion,
                dslTypes,
                routes,
                routeFiles,
                hasTests,
                modules,
                beansCount,
                configFilesCount,
                detectedRuntimes,
                allCamelVersions,
                springBootVersion,
                immutable(runtimeEvidence),
                immutable(versionEvidence));
    }

    private static Map<String, Set<String>> immutable(Map<String, Set<String>> source) {
        Map<String, Set<String>> copy = new TreeMap<>();
        source.forEach((key, value) -> copy.put(key, Collections.unmodifiableSet(new TreeSet<>(value))));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Every runtime the project's artifacts point at, with the artifacts that are the evidence. Camel Main is the
     * absence of any of these.
     */
    private static Map<String, Set<String>> detectRuntimeEvidence(ProjectGraph graph) {
        Map<String, Set<String>> runtimes = new TreeMap<>();
        for (GraphNode artifact : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String artifactId = artifact.properties().getOrDefault("artifactId", "");
            String module = artifact.properties().getOrDefault("file", "dependency");
            if (artifactId.startsWith("camel-spring-boot")) {
                runtimes.computeIfAbsent("spring-boot", k -> new TreeSet<>()).add(artifactId + " (" + module + ")");
            }
            if (artifactId.startsWith("camel-quarkus")) {
                runtimes.computeIfAbsent("quarkus", k -> new TreeSet<>()).add(artifactId + " (" + module + ")");
            }
            if ("camel-blueprint".equals(artifactId)) {
                runtimes.computeIfAbsent("karaf", k -> new TreeSet<>()).add(artifactId + " (" + module + ")");
            }
        }
        for (GraphNode managed : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            var fields = managed.properties();
            if (isImportedBom(fields)) {
                String artifact = fields.getOrDefault("artifactId", "");
                String runtime = switch (artifact) {
                    case "quarkus-camel-bom" -> "quarkus";
                    case "camel-spring-boot-bom" -> "spring-boot";
                    default -> null;
                };
                if (runtime != null) {
                    runtimes.computeIfAbsent(runtime, k -> new TreeSet<>())
                            .add(artifact + " (" + fields.get("file") + ")");
                }
            }
        }
        return runtimes;
    }

    /**
     * Every distinct Camel version the project declares, mapped to where it was declared: the {@code camel.version}
     * property, explicit {@code org.apache.camel} dependency versions, and an imported Camel BOM. A version that is
     * only a placeholder ({@code ${...}}) or inherited ({@code managed}) is not evidence.
     */
    private static Map<String, Set<String>> detectCamelVersionEvidence(ProjectGraph graph) {
        Map<String, Set<String>> versions = new TreeMap<>();

        GraphNode versionProp = graph.getNode("maven-property:camel.version");
        if (versionProp != null) {
            addVersion(versions, versionProp.properties().get("value"), "property camel.version");
        }
        for (GraphNode node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            if ("org.apache.camel".equals(node.properties().get("groupId"))) {
                addVersion(versions, node.properties().get("version"),
                        "dependency " + node.properties().get("artifactId"));
            }
        }
        for (GraphNode node : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            var fields = node.properties();
            String artifact = fields.getOrDefault("artifactId", "");
            if (isImportedBom(fields) && "org.apache.camel".equals(fields.get("groupId"))
                    && artifact.startsWith("camel-") && artifact.endsWith("-bom")) {
                addVersion(versions, resolve(graph, fields.get("version"), fields.get("file")),
                        "imported BOM " + artifact + " in " + fields.get("file"));
            }
            // Older graphs also recorded platform BOMs as core evidence. Read their actual imports above.
            if ("camel-version-evidence".equals(fields.get("kind"))
                    && !fields.getOrDefault("source", "").startsWith("imported BOM ")) {
                addVersion(versions, fields.get("version"), fields.get("source") + " in " + fields.get("file"));
            }
        }
        return versions;
    }

    private static boolean isImportedBom(Map<String, String> fields) {
        return "managed".equals(fields.get("kind")) && "pom".equals(fields.get("type"))
                && "import".equals(fields.get("scope"));
    }

    private static void addVersion(Map<String, Set<String>> versions, String version, String source) {
        if (version != null && !version.isBlank() && !"managed".equals(version) && !"unknown".equals(version)
                && !version.contains("${")) {
            versions.computeIfAbsent(version, k -> new TreeSet<>()).add(source);
        }
    }

    /**
     * Resolves a {@code ${property}} reference against the Maven properties the parser recorded; a value that is not a
     * reference, or whose property is unknown, is returned unchanged.
     */
    private static String resolve(ProjectGraph graph, String value, String file) {
        if (value == null || !value.startsWith("${") || !value.endsWith("}")) {
            return value;
        }
        GraphNode property = graph.getNode("maven-property:" + value.substring(2, value.length() - 1));
        // A legacy graph may have kept only a sibling's declaration under this global property key.
        if (property == null || (property.properties().containsKey("file")
                && !property.properties().get("file").equals(file))) {
            return value;
        }
        return property.properties().getOrDefault("value", value);
    }

    /**
     * The platform BOM version declared by the project, or {@code null} when it cannot be established. Spring Boot: the
     * imported {@code camel-spring-boot-bom} (the Camel BOM; the framework version is separate, see
     * {@link #detectSpringBootVersion}). Quarkus: the imported or dependency {@code quarkus-bom} / Quarkus platform
     * BOM. Camel Main has no platform BOM.
     */
    private static String detectPlatformBomVersion(ProjectGraph graph, String runtime) {
        if ("quarkus".equals(runtime)) {
            Map<String, Set<String>> imports = collectManagedVersions(graph, "quarkus-bom", "quarkus-camel-bom");
            if (!imports.isEmpty()) {
                return imports.size() == 1 ? imports.keySet().iterator().next() : null;
            }
            GraphNode bom = graph.getNode("maven:io.quarkus.platform:quarkus-bom");
            if (bom != null) {
                String version = bom.properties().get("version");
                if (version != null && !"managed".equals(version) && !version.contains("${")) {
                    return version;
                }
            }
        } else if ("spring-boot".equals(runtime)) {
            String gav = applicationBom(graph, runtime);
            return gav == null ? null : gav.substring(gav.lastIndexOf(':') + 1);
        }
        return null;
    }

    /** Imported Camel platform coordinates, preserving the vendor group and agreement across modules. */
    public static String applicationBom(ProjectGraph graph, String runtime) {
        if (!"quarkus".equals(runtime) && !"spring-boot".equals(runtime)) {
            return null;
        }
        String artifact = "quarkus".equals(runtime) ? "quarkus-camel-bom" : "camel-spring-boot-bom";
        Set<String> coordinates = new TreeSet<>();
        for (GraphNode node : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            var p = node.properties();
            if (isImportedBom(p) && artifact.equals(p.get("artifactId"))) {
                String version = resolve(graph, p.get("version"), p.get("file"));
                String group = p.get("groupId");
                if (version == null || version.isBlank() || version.contains("${") || "managed".equals(version)
                        || "unknown".equals(version)
                        || group == null || group.contains("${")) {
                    return null;
                }
                coordinates.add(group + ":" + artifact + ":" + version);
            }
        }
        return coordinates.size() == 1 ? coordinates.iterator().next() : null;
    }

    /**
     * The Spring Boot framework version: an imported {@code spring-boot-dependencies}, otherwise the
     * {@code spring-boot-starter-parent} parent. This is a different artifact from the Camel BOM and is kept apart so
     * the two are never mixed up. Returns null if modules disagree on the version or if the effective version cannot be
     * established from source-only evidence.
     * <p>
     * Maven assembles inheritance before importing dependency management, and its importer preserves already-present
     * management keys when processing imported BOMs. Therefore, when both a parent and an import are present with
     * different versions, the effective framework version cannot be determined from POM source alone without executing
     * Maven's model builder. In such cases, the version remains unresolved and discovery records a gap.
     */
    private static String detectSpringBootVersion(ProjectGraph graph) {
        Map<String, Set<String>> bomVersions = collectManagedVersions(graph, "spring-boot-dependencies");
        Map<String, Set<String>> parentVersions = collectParentVersions(graph, "spring-boot-starter-parent");

        // Compute effective version per module, recognizing when source-only evidence is insufficient
        Map<String, String> effectiveVersions = new TreeMap<>();
        Set<String> allModules = new TreeSet<>();
        bomVersions.values().forEach(allModules::addAll);
        parentVersions.values().forEach(allModules::addAll);

        for (String module : allModules) {
            String importVersion = null;
            String parentVersion = null;

            // Check if this module has an import
            for (Map.Entry<String, Set<String>> entry : bomVersions.entrySet()) {
                if (entry.getValue().contains(module)) {
                    importVersion = entry.getKey();
                    break;
                }
            }

            // Check if this module has a parent
            for (Map.Entry<String, Set<String>> entry : parentVersions.entrySet()) {
                if (entry.getValue().contains(module)) {
                    parentVersion = entry.getKey();
                    break;
                }
            }

            // Determine effective version for this module
            if (importVersion != null && parentVersion != null) {
                // Both present: can only establish version if they agree
                if (importVersion.equals(parentVersion)) {
                    effectiveVersions.put(module, importVersion);
                } else {
                    // Different versions: cannot determine effective version from source alone
                    return null;
                }
            } else if (importVersion != null) {
                // Only import present
                effectiveVersions.put(module, importVersion);
            } else if (parentVersion != null) {
                // Only parent present
                effectiveVersions.put(module, parentVersion);
            }
        }

        // If all modules agree on the effective version, return it; otherwise return null
        Set<String> distinctVersions = new TreeSet<>(effectiveVersions.values());
        return distinctVersions.size() == 1 ? distinctVersions.iterator().next() : null;
    }

    /**
     * Collects all distinct versions of the given managed artifacts across all modules, with their module provenance.
     * Returns a map of version → set of sources (e.g., "4.8.0" → {"module-a/pom.xml"}).
     */
    private static Map<String, Set<String>> collectManagedVersions(ProjectGraph graph, String... artifactIds) {
        List<String> wanted = List.of(artifactIds);
        Map<String, Set<String>> versions = new TreeMap<>();
        for (GraphNode managed : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            if ("managed".equals(managed.properties().get("kind"))
                    && wanted.contains(managed.properties().get("artifactId"))) {
                String version = resolve(graph, managed.properties().get("version"), managed.properties().get("file"));
                String file = managed.properties().get("file");
                if (version != null && !"managed".equals(version) && !version.contains("${") && file != null) {
                    versions.computeIfAbsent(version, k -> new TreeSet<>()).add(file);
                }
            }
        }
        return versions;
    }

    /**
     * Collects all distinct versions of the given parent artifacts across all modules, with their module provenance.
     * Returns a map of version → set of sources.
     */
    private static Map<String, Set<String>> collectParentVersions(ProjectGraph graph, String artifactId) {
        Map<String, Set<String>> versions = new TreeMap<>();
        for (GraphNode parent : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            if ("parent".equals(parent.properties().get("kind"))
                    && artifactId.equals(parent.properties().get("artifactId"))) {
                String version = resolve(graph, parent.properties().get("version"), parent.properties().get("file"));
                String file = parent.properties().get("file");
                if (version != null && !version.contains("${") && !"null".equals(version) && file != null) {
                    versions.computeIfAbsent(version, k -> new TreeSet<>()).add(file);
                }
            }
        }
        return versions;
    }

    private static Set<DslType> detectDslTypes(ProjectGraph graph) {
        Set<DslType> dslTypes = new HashSet<>();

        // Check for YAML routes
        for (GraphNode node : graph.findByType(NodeType.CAMEL_ROUTE)) {
            String file = node.properties().get("file");
            if (file != null) {
                if (file.endsWith(".yaml") || file.endsWith(".yml")) {
                    dslTypes.add(DslType.YAML);
                } else if (file.endsWith(".xml")) {
                    dslTypes.add(DslType.XML);
                } else if (file.endsWith(".java")) {
                    dslTypes.add(DslType.JAVA);
                } else if (file.endsWith(".groovy")) {
                    dslTypes.add(DslType.GROOVY);
                }
            }
        }

        return dslTypes;
    }

    /**
     * Route IDs, one per route. A file can define several routes, so this list is what route counts must use.
     */
    private static List<String> detectRoutes(ProjectGraph graph) {
        List<String> routes = new ArrayList<>();
        for (GraphNode node : graph.findByType(NodeType.CAMEL_ROUTE)) {
            String routeId = node.properties().get("routeId");
            if (routeId != null && !routeId.isEmpty()) {
                routes.add(routeId);
            }
        }
        return routes;
    }

    /**
     * Unique, sorted route source files. Used for the baseline inventory so later stages can tell which files existed
     * before a feature was added.
     */
    private static List<String> detectRouteFiles(ProjectGraph graph) {
        Set<String> routeFiles = new HashSet<>();
        for (GraphNode node : graph.findByType(NodeType.CAMEL_ROUTE)) {
            String file = node.properties().get("file");
            if (file != null && !file.isEmpty()) {
                routeFiles.add(file);
            }
        }
        return routeFiles.stream().sorted().toList();
    }

    private static boolean detectTests(ProjectGraph graph) {
        // A dependency on a reactor module points at that module's own artifact node, which describes the module
        // rather than how a consumer depends on it, so the scope is carried by the edge.
        for (GraphEdge edge : graph.getEdges()) {
            if (edge.type().equals(EdgeType.DEPENDS_ON) && "test".equals(edge.properties().get("scope"))) {
                return true;
            }
        }

        // Graphs written before the scope moved onto the edge, and parsers that record only an artifact, keep it here.
        for (GraphNode node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String scope = node.properties().get("scope");
            if ("test".equals(scope)) {
                return true;
            }
        }

        // Look for Java test files
        for (GraphNode node : graph.findByType(NodeType.CLASS)) {
            String file = node.properties().get("file");
            if (file != null && file.contains("/test/") && !"yaml".equals(node.properties().get("source"))) {
                return true;
            }
        }

        return false;
    }

    public enum DslType {
        YAML,
        XML,
        JAVA,
        GROOVY
    }

    /**
     * @param runtime            the single detected runtime, or {@code null} when conflicting runtimes were found
     * @param camelVersion       the single detected Camel version, or {@code null} when none or several were found
     * @param platformBomVersion the declared platform BOM version, or {@code null} when it could not be established
     * @param routes             route IDs (one entry per route)
     * @param routeFiles         unique route source files, sorted
     * @param detectedRuntimes   every runtime found
     * @param allCamelVersions   every Camel version found
     * @param springBootVersion  the Spring Boot framework version (Spring Boot runtime only), or {@code null}
     * @param runtimeEvidence    for every detected runtime, the artifacts that point at it
     * @param versionEvidence    for every detected Camel version, where it was declared
     */
    public record DiscoveryResult(
            String runtime,
            String camelVersion,
            String platformBomVersion,
            Set<DslType> dslTypes,
            List<String> routes,
            List<String> routeFiles,
            boolean hasTests,
            List<String> modules,
            int beansCount,
            int configFilesCount,
            Set<String> detectedRuntimes,
            Set<String> allCamelVersions,
            String springBootVersion,
            Map<String, Set<String>> runtimeEvidence,
            Map<String, Set<String>> versionEvidence) {

        public boolean isUnsupportedVersion() {
            return isUnsupportedVersion(camelVersion);
        }

        /** Applies the same support policy to source-discovered and Maven-resolved versions. */
        public static boolean isUnsupportedVersion(String version) {
            return version != null && version.startsWith("3.");
        }

        /** True when more than one runtime or more than one Camel version was found: nothing may be locked. */
        public boolean hasConflict() {
            return detectedRuntimes.size() > 1 || allCamelVersions.size() > 1;
        }

        /**
         * Reasons the detected runtime/DSL combination is outside the supported scope (Camel 4, YAML routes, Camel
         * Main, Spring Boot or Quarkus). Each entry is an actionable sentence. Empty when the combination is supported
         * or when there is nothing detected to judge (that case is reported by {@link #coverageGaps()}).
         */
        public List<String> unsupportedCombinationReasons() {
            List<String> reasons = new ArrayList<>();
            if (detectedRuntimes.contains("karaf")) {
                reasons.add("Runtime 'karaf' (camel-blueprint) is not supported. Existing-project features support "
                            + "Camel Main, Spring Boot and Quarkus.");
            }
            if (!dslTypes.isEmpty() && !dslTypes.contains(DslType.YAML)) {
                reasons.add("No YAML routes were found; detected DSL: " + dslTypes.stream().map(Enum::name).sorted()
                        .collect(java.util.stream.Collectors.joining(", "))
                            + ". Existing-project features currently support YAML routes only, and the DSL is never "
                            + "converted.");
            }
            return List.copyOf(reasons);
        }

        /**
         * Things the graph could not determine, so the workflow must inspect the source or ask instead of assuming.
         * Each entry is an actionable sentence.
         */
        public List<String> coverageGaps() {
            List<String> gaps = new ArrayList<>();

            // Conflicting evidence is never resolved by picking one: the constraint stays unlocked until the user
            // resolves it.
            if (detectedRuntimes.size() > 1) {
                gaps.add("Conflicting runtimes found: " + describe(runtimeEvidence)
                         + ". The runtime is not locked. Resolve which runtime this project uses before planning.");
            }
            if (allCamelVersions.isEmpty() && ("spring-boot".equals(runtime) || "quarkus".equals(runtime))) {
                gaps.add(UNRESOLVED_PLATFORM_CORE);
            }
            if (allCamelVersions.size() > 1) {
                gaps.add("Conflicting Camel versions found: " + describe(versionEvidence)
                         + ". The Camel version is not locked. Align the declarations before planning.");
            }
            if (platformBomVersion == null && ("spring-boot".equals(runtime) || "quarkus".equals(runtime))) {
                gaps.add("The " + runtime + " platform BOM version could not be established from the pom (no imported "
                         + (runtime.equals("spring-boot") ? "camel-spring-boot-bom" : "quarkus-bom")
                         + " with a resolvable version). Inspect the pom and confirm the BOM version before planning.");
            }
            if ("spring-boot".equals(runtime) && springBootVersion == null) {
                gaps.add("The Spring Boot framework version could not be established (no spring-boot-dependencies "
                         + "import or spring-boot-starter-parent). Inspect the pom before planning.");
            }

            if (routes.isEmpty()) {
                gaps.add("No routes were found in the project graph. Inspect the existing route sources before "
                         + "changing them.");
            }
            if (dslTypes.contains(DslType.YAML) && dslTypes.size() > 1) {
                gaps.add("Routes in more than one DSL were found (" + dslTypes.stream().map(Enum::name).sorted()
                        .collect(java.util.stream.Collectors.joining(", "))
                         + "). New routes use YAML; do not convert the others.");
            }
            return List.copyOf(gaps);
        }

        public String primaryDsl() {
            if (dslTypes.isEmpty()) {
                return "unknown";
            }
            // Prefer YAML > XML > Java > Groovy
            if (dslTypes.contains(DslType.YAML)) {
                return "yaml";
            }
            if (dslTypes.contains(DslType.XML)) {
                return "xml";
            }
            if (dslTypes.contains(DslType.JAVA)) {
                return "java";
            }
            return "groovy";
        }

        private static String describe(Map<String, Set<String>> evidence) {
            return evidence.entrySet().stream()
                    .map(e -> e.getKey() + " [" + String.join("; ", e.getValue()) + "]")
                    .collect(java.util.stream.Collectors.joining(", "));
        }
    }

    /**
     * Maven modules below the project root: the directory of every parsed {@code pom.xml} other than the root one.
     * {@code PomParser} records the pom path on the project's {@code MAVEN_ARTIFACT} node. Empty for a single-module
     * project.
     */
    private static List<String> detectModules(ProjectGraph graph) {
        Set<String> modules = new HashSet<>();
        for (GraphNode node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String file = node.properties().get("file");
            if (file == null) {
                continue;
            }
            String normalized = file.replace('\\', '/');
            int lastSlash = normalized.lastIndexOf('/');
            if (normalized.endsWith("pom.xml") && lastSlash > 0) {
                modules.add(normalized.substring(0, lastSlash));
            }
        }
        return modules.stream().sorted().toList();
    }

    /**
     * Number of classes the Java parser flagged as beans ({@code bean=true}, set for Spring, CDI and similar
     * annotations). Classes registered another way, such as in a {@code @Configuration} {@code @Bean} method or YAML
     * beans, are not counted.
     */
    private static int detectBeansCount(ProjectGraph graph) {
        int count = 0;
        for (GraphNode node : graph.findByType(NodeType.CLASS)) {
            if ("true".equals(node.properties().get("bean"))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Number of distinct application configuration files ({@code application*.properties}) the graph read. Maven
     * {@code <properties>} also appear as {@code CONFIG_PROPERTY} nodes, so pom files are excluded. Properties files
     * are the only configuration format the graph parses today; {@code application.yml} is not counted.
     */
    private static int detectConfigFilesCount(ProjectGraph graph) {
        Set<String> files = new HashSet<>();
        for (GraphNode node : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            String file = node.properties().get("file");
            if (file != null && !file.endsWith("pom.xml")) {
                files.add(file.replace('\\', '/'));
            }
        }
        return files.size();
    }
}
