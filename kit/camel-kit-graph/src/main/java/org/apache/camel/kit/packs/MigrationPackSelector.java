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
package org.apache.camel.kit.packs;

import java.util.*;
import java.util.Locale;
import java.util.stream.Collectors;

import org.apache.camel.kit.graph.ProjectGraph;

/**
 * Handles scope selection when multiple migration packs detect the same project.
 *
 * Per Issue #200: "Only one migration and source scope per run." When testing mixed projects (e.g., Mule/BizTalk
 * directory or Fuse with Camel dependencies), the system should request user choice when evidence is ambiguous.
 *
 * Both guided and direct migration modes must be preserved.
 */
public class MigrationPackSelector {

    private final List<MigrationPack> availablePacks;
    private final double CONFIDENCE_THRESHOLD = 0.3;
    private final double AMBIGUOUS_THRESHOLD = 0.2; // If two packs are within this range, ask user

    public MigrationPackSelector(List<MigrationPack> availablePacks) {
        this.availablePacks = availablePacks;
    }

    /**
     * Detect and select the appropriate migration pack for the given project.
     *
     * @param  graph             Project graph to analyze
     * @param  userSpecifiedPack User-specified pack ID (from --source-platform), or null for auto-detect
     * @return                   Selected migration pack, or empty if none applicable
     */
    public static String normalizePackId(String name) {
        if (name == null) {
            return null;
        }
        String lower = name.toLowerCase(Locale.ROOT).trim();
        return switch (lower) {
            case "mulesoft", "mule" -> "mule";
            case "camel", "camel-upgrade" -> "camel-upgrade";
            case "fuse", "redhat-fuse", "jboss-fuse" -> "fuse";
            case "biztalk" -> "biztalk";
            default -> lower;
        };
    }

    /**
     * Detect and select the appropriate migration pack for the given project.
     *
     * @param  graph             Project graph to analyze
     * @param  userSpecifiedPack User-specified pack ID (from --source-platform), or null for auto-detect
     * @return                   Selected migration pack, or empty if none applicable or ambiguous
     */
    public Optional<MigrationPack> selectPack(ProjectGraph graph, String userSpecifiedPack) {
        // Direct mode: user specified a pack explicitly
        if (userSpecifiedPack != null && !userSpecifiedPack.equalsIgnoreCase("auto")) {
            String normalized = normalizePackId(userSpecifiedPack);
            return availablePacks.stream()
                    .filter(pack -> pack.packId().equalsIgnoreCase(normalized)
                            || pack.packId().equalsIgnoreCase(userSpecifiedPack))
                    .findFirst();
        }

        // Guided mode: auto-detect
        Map<MigrationPack, Double> confidenceScores = detectAll(graph);

        // Filter out packs below threshold
        List<Map.Entry<MigrationPack, Double>> candidates = confidenceScores.entrySet().stream()
                .filter(entry -> entry.getValue() >= CONFIDENCE_THRESHOLD)
                .sorted(Map.Entry.<MigrationPack, Double>comparingByValue().reversed())
                .collect(Collectors.toList());

        if (candidates.isEmpty()) {
            return Optional.empty();
        }

        // Single clear candidate
        if (candidates.size() == 1) {
            return Optional.of(candidates.get(0).getKey());
        }

        // Multiple candidates - check if ambiguous
        double topScore = candidates.get(0).getValue();
        double secondScore = candidates.get(1).getValue();

        if (Math.abs(topScore - secondScore) <= AMBIGUOUS_THRESHOLD) {
            // Ambiguous - wait for user's explicit source choice
            System.err.println("WARN: Multiple migration sources detected:");
            for (Map.Entry<MigrationPack, Double> entry : candidates) {
                System.err.println(String.format(Locale.ROOT, "  - %s (confidence: %.2f)",
                        entry.getKey().displayName(), entry.getValue()));
            }
            System.err.println("Please explicitly choose a source platform using --source-platform=<packId>");
            return Optional.empty();
        }

        // Clear winner
        return Optional.of(candidates.get(0).getKey());
    }

    /**
     * Detect all packs and their confidence scores.
     *
     * @param  graph Project graph
     * @return       Map of packs to confidence scores (0.0-1.0)
     */
    public Map<MigrationPack, Double> detectAll(ProjectGraph graph) {
        Map<MigrationPack, Double> scores = new LinkedHashMap<>();
        for (MigrationPack pack : availablePacks) {
            double confidence = pack.detectSource(graph);
            scores.put(pack, confidence);
        }
        return scores;
    }

    /**
     * Check if the project contains evidence of multiple migration sources.
     *
     * @param  graph Project graph
     * @return       true if multiple packs have confidence > threshold
     */
    public boolean isMixedProject(ProjectGraph graph) {
        long count = detectAll(graph).values().stream()
                .filter(confidence -> confidence >= CONFIDENCE_THRESHOLD)
                .count();
        return count > 1;
    }

    /**
     * Get user-friendly prompt for ambiguous projects with source path.
     *
     * @param  graph      Project graph
     * @param  sourcePath Path to the source directory being analyzed
     * @return            List of detected packs with confidence scores
     */
    public List<PackDetectionResult> getDetectionResults(ProjectGraph graph, java.nio.file.Path sourcePath) {
        return detectAll(graph).entrySet().stream()
                .filter(entry -> entry.getValue() >= CONFIDENCE_THRESHOLD)
                .sorted(Map.Entry.<MigrationPack, Double>comparingByValue().reversed())
                .map(entry -> {
                    java.nio.file.Path packPath = entry.getKey().detectSourcePaths(graph).stream()
                            .findFirst()
                            .or(() -> entry.getKey().detectSourcePath(graph))
                            .orElse(sourcePath);
                    if (sourcePath != null && packPath != null && !packPath.startsWith(sourcePath)) {
                        packPath = sourcePath.resolve(packPath).normalize();
                    }
                    return new PackDetectionResult(
                            entry.getKey().packId(),
                            entry.getKey().displayName(),
                            entry.getValue(),
                            entry.getKey().detectVersion(graph).orElse("unknown"),
                            packPath);
                })
                .collect(Collectors.toList());
    }

    /**
     * Helper to find the directory containing nodes of the given types in a project graph.
     */
    public static Optional<java.nio.file.Path> findEvidenceDirectory(
            ProjectGraph graph, org.apache.camel.kit.graph.model.NodeType... nodeTypes) {
        List<java.nio.file.Path> paths = new ArrayList<>();
        for (var type : nodeTypes) {
            for (var node : graph.findByType(type)) {
                String file = node.properties().get("file");
                if (file != null && !file.isBlank()) {
                    java.nio.file.Path p = java.nio.file.Path.of(file).normalize();
                    if (p.getParent() == null) {
                        // A root-level source file makes the project root the only boundary that includes all evidence.
                        return Optional.of(java.nio.file.Path.of("."));
                    }
                    java.nio.file.Path dir = p.getParent();
                    paths.add(dir == null ? java.nio.file.Path.of(".") : dir);
                }
            }
        }
        if (paths.isEmpty()) {
            return Optional.empty();
        }
        java.nio.file.Path common = paths.get(0);
        for (int i = 1; i < paths.size(); i++) {
            common = commonPrefix(common, paths.get(i));
            if (common == null) {
                break;
            }
        }
        if (common == null || common.toString().isEmpty()) {
            // Evidence in separate top-level directories belongs to the project as a whole.
            return Optional.of(java.nio.file.Path.of("."));
        }
        return Optional.of(common);
    }

    /**
     * Find the common application boundary for evidence, preferring the Maven module that owns each source file. Maven
     * artifacts in sibling modules must not widen a selected migration into an unrelated application.
     */
    public static Optional<java.nio.file.Path> findEvidenceDirectoryInMavenModules(
            ProjectGraph graph, org.apache.camel.kit.graph.model.NodeType... nodeTypes) {
        return findEvidenceDirectoryInMavenModules(graph, null, nodeTypes);
    }

    /**
     * Like {@link #findEvidenceDirectoryInMavenModules(ProjectGraph, org.apache.camel.kit.graph.model.NodeType...)},
     * but only evidence owned by a Maven module that declares family evidence counts. The test receives the fields of
     * each per-POM version or BOM node (see {@link #modulesWithFamilyEvidence}). Unscoped legacy graph evidence counts
     * when no POM provenance exists. POM-scoped evidence only includes that application POM and children that declare
     * it as a Maven parent; an aggregator does not own every directory below it.
     */
    public static Optional<java.nio.file.Path> findEvidenceDirectoryInMavenModules(
            ProjectGraph graph, java.util.function.Predicate<Map<String, String>> familyEvidence,
            org.apache.camel.kit.graph.model.NodeType... nodeTypes) {
        return findEvidenceDirectoryInMavenModules(graph, familyEvidence, true, nodeTypes);
    }

    public static Optional<java.nio.file.Path> findEvidenceDirectoryInMavenModules(
            ProjectGraph graph, java.util.function.Predicate<Map<String, String>> familyEvidence,
            boolean includeParentEvidence, org.apache.camel.kit.graph.model.NodeType... nodeTypes) {
        List<java.nio.file.Path> owningDirectories
                = findEvidenceDirectoriesInMavenModules(graph, familyEvidence, includeParentEvidence, nodeTypes);
        if (owningDirectories.isEmpty()) {
            return Optional.empty();
        }
        java.nio.file.Path boundary = commonDirectory(owningDirectories);
        return Optional.of(boundary.toString().isEmpty() ? java.nio.file.Path.of(".") : boundary);
    }

    /** Return each distinct Maven module root owning selected family evidence. */
    public static List<java.nio.file.Path> findEvidenceDirectoriesInMavenModules(
            ProjectGraph graph, java.util.function.Predicate<Map<String, String>> familyEvidence,
            org.apache.camel.kit.graph.model.NodeType... nodeTypes) {
        return findEvidenceDirectoriesInMavenModules(graph, familyEvidence, true, nodeTypes);
    }

    /** Like the family-scoped overload, with an option to require the application POM to carry effective evidence. */
    public static List<java.nio.file.Path> findEvidenceDirectoriesInMavenModules(
            ProjectGraph graph, java.util.function.Predicate<Map<String, String>> familyEvidence,
            boolean includeParentEvidence, org.apache.camel.kit.graph.model.NodeType... nodeTypes) {
        List<java.nio.file.Path> evidenceFiles = new ArrayList<>();
        for (var type : nodeTypes) {
            for (var node : graph.findByType(type)) {
                String file = node.properties().get("file");
                if (file == null || file.isBlank()) {
                    continue;
                }
                java.nio.file.Path path = relativePath(file);
                if (path != null) {
                    evidenceFiles.add(path);
                }
            }
        }
        if (evidenceFiles.isEmpty()) {
            return familyEvidence == null
                    ? List.of()
                    : modulesWithFamilyEvidence(graph, familyEvidence, includeParentEvidence);
        }

        List<java.nio.file.Path> pomDirectories = graph
                .findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .map(node -> node.properties().get("file"))
                .filter(Objects::nonNull)
                .map(MigrationPackSelector::relativePath)
                .filter(Objects::nonNull)
                .filter(path -> path.getFileName() != null && path.getFileName().toString().equals("pom.xml"))
                .map(java.nio.file.Path::getParent)
                .map(path -> path == null ? java.nio.file.Path.of("") : path)
                .distinct()
                .toList();
        List<java.nio.file.Path> familyModules = familyEvidence == null
                ? List.of()
                : modulesWithFamilyEvidence(graph, familyEvidence, includeParentEvidence);
        boolean hasPomScopedFamilyEvidence = familyEvidence != null
                && graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                        .map(node -> node.properties())
                        .anyMatch(fields -> familyEvidence.test(fields) && fields.get("file") != null);
        if (hasPomScopedFamilyEvidence && familyModules.isEmpty()) {
            return List.of();
        }

        List<java.nio.file.Path> owningDirectories = new ArrayList<>();
        for (java.nio.file.Path evidence : evidenceFiles) {
            java.nio.file.Path evidenceDirectory = evidence.getParent();
            if (evidenceDirectory == null) {
                evidenceDirectory = java.nio.file.Path.of("");
            }
            java.nio.file.Path evidencePath = evidenceDirectory;
            java.nio.file.Path owner;
            if (pomDirectories.isEmpty() && !familyModules.isEmpty()) {
                owner = familyModules.stream().filter(evidencePath::startsWith)
                        .max(Comparator.comparingInt(MigrationPackSelector::pathDepth)).orElse(evidencePath);
            } else {
                owner = pomDirectories.stream()
                        .filter(directory -> directory.toString().isEmpty() || evidencePath.startsWith(directory))
                        .max(Comparator.comparingInt(MigrationPackSelector::pathDepth))
                        .orElse(evidencePath);
            }
            if (!familyModules.isEmpty() && !familyModules.contains(owner)) {
                continue;
            }
            owningDirectories.add(owner);
        }
        if (familyEvidence != null) {
            // A family-specific POM remains a candidate even when its application has no parsed route.
            owningDirectories.addAll(familyModules);
        }
        return owningDirectories.stream().distinct().sorted(Comparator.comparing(java.nio.file.Path::toString))
                .toList();
    }

    /**
     * Directories of the POMs that declare Camel version evidence, a managed BOM or a parent accepted by
     * {@code familyEvidence}.
     */
    public static List<java.nio.file.Path> modulesWithFamilyEvidence(
            ProjectGraph graph, java.util.function.Predicate<Map<String, String>> familyEvidence) {
        return modulesWithFamilyEvidence(graph, familyEvidence, true);
    }

    /** Return application POMs with matching effective evidence, optionally following exact Maven parent GAVs. */
    public static List<java.nio.file.Path> modulesWithFamilyEvidence(
            ProjectGraph graph, java.util.function.Predicate<Map<String, String>> familyEvidence,
            boolean includeParentEvidence) {
        Map<java.nio.file.Path, Map<String, String>> poms = new LinkedHashMap<>();
        Map<String, java.nio.file.Path> pomCoordinates = new HashMap<>();
        for (var node : graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT)) {
            String file = node.properties().get("file");
            if (file == null || !file.endsWith("pom.xml")) {
                continue;
            }
            java.nio.file.Path path = relativePath(file);
            if (path == null) {
                continue;
            }
            java.nio.file.Path directory = path.getParent() == null ? java.nio.file.Path.of("") : path.getParent();
            poms.put(directory, node.properties());
            pomCoordinates.put(pomCoordinate(node.properties()), directory);
        }
        Set<java.nio.file.Path> evidencePoms = new HashSet<>();
        for (var node : graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY)) {
            var fields = node.properties();
            String file = fields.get("file");
            String kind = fields.get("kind");
            boolean evidence = "camel-version-evidence".equals(kind)
                    || "camel-starter-version-evidence".equals(kind)
                    || "managed".equals(kind) || "parent".equals(kind);
            if (!evidence || file == null || !familyEvidence.test(fields)) {
                continue;
            }
            java.nio.file.Path pom = relativePath(file);
            if (pom != null) {
                java.nio.file.Path directory = pom.getParent() == null ? java.nio.file.Path.of("") : pom.getParent();
                evidencePoms.add(directory);
            }
        }
        if (evidencePoms.isEmpty()) {
            return List.of();
        }

        // A BOM in an aggregator applies to children only when they actually inherit that POM. Directory ancestry
        // alone is not Maven inheritance and must not classify unrelated sibling applications.
        Map<java.nio.file.Path, String> parentCoordinates = new HashMap<>();
        for (var node : graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY)) {
            var fields = node.properties();
            if (!"parent".equals(fields.get("kind")) || fields.get("file") == null) {
                continue;
            }
            java.nio.file.Path pom = relativePath(fields.get("file"));
            if (pom != null) {
                java.nio.file.Path directory = pom.getParent() == null ? java.nio.file.Path.of("") : pom.getParent();
                parentCoordinates.put(directory, pomCoordinate(fields));
            }
        }
        List<java.nio.file.Path> applications = new ArrayList<>();
        for (var entry : poms.entrySet()) {
            if ("pom".equals(entry.getValue().get("packaging"))) {
                continue;
            }
            java.nio.file.Path current = entry.getKey();
            Set<java.nio.file.Path> visited = new HashSet<>();
            while (current != null && visited.add(current)) {
                if (evidencePoms.contains(current)) {
                    applications.add(entry.getKey());
                    break;
                }
                if (!includeParentEvidence) {
                    break;
                }
                String parent = parentCoordinates.get(current);
                current = parent == null ? null : pomCoordinates.get(parent);
            }
        }
        // Older/synthetic graphs can have family evidence but no POM artifact nodes. Preserve direct evidence roots.
        if (poms.isEmpty()) {
            applications.addAll(evidencePoms);
        }
        return applications.stream().distinct().sorted(Comparator.comparing(java.nio.file.Path::toString)).toList();
    }

    /** True when a graph POM record identifies {@code file} as a non-aggregator application module. */
    public static boolean isApplicationPom(ProjectGraph graph, String file) {
        if (file == null) {
            return false;
        }
        return graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .map(node -> node.properties())
                .anyMatch(fields -> file.equals(fields.get("file")) && !"pom".equals(fields.get("packaging")));
    }

    private static String pomCoordinate(Map<String, String> fields) {
        return fields.getOrDefault("groupId", "") + ":" + fields.getOrDefault("artifactId", "") + ":"
               + fields.getOrDefault("version", "");
    }

    private static java.nio.file.Path relativePath(String value) {
        java.nio.file.Path path = java.nio.file.Path.of(value.replace('\\', '/')).normalize();
        return path.isAbsolute() || path.startsWith("..") ? null : path;
    }

    private static int pathDepth(java.nio.file.Path path) {
        return path.toString().isEmpty() ? 0 : path.getNameCount();
    }

    private static java.nio.file.Path commonDirectory(List<java.nio.file.Path> directories) {
        java.nio.file.Path common = directories.getFirst();
        for (int i = 1; i < directories.size(); i++) {
            java.nio.file.Path candidate = directories.get(i);
            while (!candidate.startsWith(common) && common.getParent() != null) {
                common = common.getParent();
            }
            if (!candidate.startsWith(common)) {
                return java.nio.file.Path.of("");
            }
        }
        return common;
    }

    private static java.nio.file.Path commonPrefix(java.nio.file.Path p1, java.nio.file.Path p2) {
        int count = Math.min(p1.getNameCount(), p2.getNameCount());
        int match = 0;
        for (int i = 0; i < count; i++) {
            if (p1.getName(i).equals(p2.getName(i))) {
                match++;
            } else {
                break;
            }
        }
        if (match == 0) {
            return null;
        }
        java.nio.file.Path result = p1.getName(0);
        for (int i = 1; i < match; i++) {
            result = result.resolve(p1.getName(i));
        }
        return result;
    }

    /**
     * Get detection results without source path (backward compatibility).
     *
     * @deprecated Use getDetectionResults(graph, sourcePath) instead
     */
    @Deprecated
    public List<PackDetectionResult> getDetectionResults(ProjectGraph graph) {
        return getDetectionResults(graph, null);
    }

    /**
     * Result of pack detection for UI/CLI display. Per review feedback: Includes source path so users can choose
     * migration per directory.
     */
    public static class PackDetectionResult {
        public final String packId;
        public final String displayName;
        public final double confidence;
        public final String detectedVersion;
        public final java.nio.file.Path sourcePath;

        public PackDetectionResult(String packId, String displayName, double confidence, String detectedVersion,
                                   java.nio.file.Path sourcePath) {
            this.packId = packId;
            this.displayName = displayName;
            this.confidence = confidence;
            this.detectedVersion = detectedVersion;
            this.sourcePath = sourcePath;
        }

        @Override
        public String toString() {
            String pathStr = sourcePath != null ? " at " + sourcePath : "";
            return String.format(Locale.ROOT, "%s (v%s, confidence: %.1f%%%s)",
                    displayName, detectedVersion, confidence * 100, pathStr);
        }
    }
}
