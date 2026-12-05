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
        if (userSpecifiedPack != null && !userSpecifiedPack.equals("auto")) {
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
                    java.nio.file.Path packPath = entry.getKey().detectSourcePath(graph)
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
                    java.nio.file.Path dir = p.getParent();
                    if (dir != null) {
                        paths.add(dir);
                    }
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
            java.nio.file.Path first = paths.get(0);
            if (first.getNameCount() > 0) {
                return Optional.of(first.getName(0));
            }
            return Optional.empty();
        }
        return Optional.of(common);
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
