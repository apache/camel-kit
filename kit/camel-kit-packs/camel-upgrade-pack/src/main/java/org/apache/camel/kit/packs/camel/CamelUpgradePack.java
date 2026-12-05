package org.apache.camel.kit.packs.camel;

import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.adapter.camel.CamelGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.graph.model.NodeType;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * Camel upgrade pack - handles Apache Camel 2.x and 3.x to Camel 4.x migrations.
 *
 * This pack is responsible for: - Detecting Camel 2.x and 3.x projects - Upgrading to Camel 4.x with YAML DSL -
 * Handling breaking API changes - Component deprecations and replacements
 *
 * Separated from Fuse migration per Issue #200. Note: Does NOT include JBoss Fuse - see FuseMigrationPack for that.
 */
public class CamelUpgradePack implements MigrationPack {

    private final CamelGraphAdapter graphAdapter = new CamelGraphAdapter();

    @Override
    public String packId() {
        return "camel-upgrade";
    }

    @Override
    public String displayName() {
        return "Apache Camel Upgrade (2.x/3.x → 4.x)";
    }

    @Override
    public List<String> supportedVersions() {
        // Separate testing required for each version per Issue #200
        return List.of("2.x", "3.x");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        // Check for Apache Camel dependencies (but NOT Fuse)
        String camelVersion = RuntimeDetector.findArtifactVersion(graph, "org.apache.camel", "camel-core");
        if (camelVersion == null) {
            camelVersion = RuntimeDetector.findMavenProperty(graph, "camel.version");
        }

        if (camelVersion != null) {
            // Check it's NOT a Fuse/Red Hat version
            if (!camelVersion.contains("redhat") && !camelVersion.contains("fuse")) {
                if (camelVersion.startsWith("2.") || camelVersion.startsWith("3.")) {
                    return 1.0;
                }
            }
            // Known version (e.g. Camel 4.x or Fuse) rules out legacy 2.x/3.x upgrade
            return 0.0;
        }

        // Only fallback to route-count check when version evidence is genuinely missing
        int routes = graph.findByType(NodeType.CAMEL_ROUTE).size();
        if (routes > 0) {
            return 0.5; // Might be Camel without version info
        }

        return 0.0;
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Parsers registered via pack.yaml descriptor
        // See camel-upgrade-pack/src/main/resources/META-INF/camel-kit/packs/camel-upgrade/pack.yaml
        // Per review feedback: Point to shipped guides in the packaged catalog
        return List.of(
                "skills/camel-migrate/guides/camel-version-phase1.md",
                "skills/camel-migrate/guides/camel-version-phase2.md",
                "skills/camel-migrate/guides/camel2-component-mapping.md",
                "skills/camel-migrate/guides/camel2-eip-mapping.md",
                "skills/camel-migrate/guides/camel2-platform-changes.md");
    }

    @Override
    public boolean enabledByDefault() {
        return false;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        String camelVersion = RuntimeDetector.findArtifactVersion(graph, "org.apache.camel", "camel-core");
        if (camelVersion == null) {
            camelVersion = RuntimeDetector.findMavenProperty(graph, "camel.version");
        }

        if (camelVersion != null && !camelVersion.contains("redhat") && !camelVersion.contains("fuse")) {
            if (camelVersion.startsWith("2.")) {
                return Optional.of("2.x");
            } else if (camelVersion.startsWith("3.")) {
                return Optional.of("3.x");
            }
        }

        return Optional.empty();
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectory(
                graph, NodeType.CAMEL_ROUTE);
    }
}
