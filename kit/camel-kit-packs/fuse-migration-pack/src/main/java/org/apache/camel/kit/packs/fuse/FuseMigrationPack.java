package org.apache.camel.kit.packs.fuse;

import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.adapter.camel.CamelGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * Fuse migration pack - handles JBoss Fuse 6.x and 7.x to modern Camel 4.x migrations.
 *
 * This pack is responsible for: - Detecting JBoss Fuse 6.x and 7.x projects - Migrating to Camel 4.x with YAML DSL -
 * Handling Red Hat-specific components and configurations - Dealing with Fuse-specific dependencies (redhat-/fuse-
 * version qualifiers)
 *
 * Separated from Camel upgrade pack per Issue #200. Each version (6.x and 7.x) needs separate testing.
 */
public class FuseMigrationPack implements MigrationPack {

    private final CamelGraphAdapter graphAdapter = new CamelGraphAdapter();

    @Override
    public String packId() {
        return "fuse";
    }

    @Override
    public String displayName() {
        return "JBoss Fuse Migration (6.x/7.x → Camel 4.x)";
    }

    @Override
    public List<String> supportedVersions() {
        // Separate testing required for each version per Issue #200
        return List.of("6.x", "7.x");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        // Per review feedback: Use RuntimeDetector.isFuseProject() which checks
        // managed dependencies and distinguishes Fuse 6/7 from RH Camel 3.x
        return RuntimeDetector.isFuseProject(graph) ? 1.0 : 0.0;
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        // Fuse uses same graph structure as Camel
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Parsers registered via pack.yaml descriptor
        // See fuse-migration-pack/src/main/resources/META-INF/camel-kit/packs/fuse/pack.yaml
        // Per review feedback: Point to shipped guides (Fuse 6/7 used Camel 2.x, so camel2 guides apply)
        return List.of(
                "skills/camel-migrate/guides/camel-version-phase1.md",
                "skills/camel-migrate/guides/camel-version-phase2.md",
                "skills/camel-migrate/guides/camel2-component-mapping.md",
                "skills/camel-migrate/guides/camel2-platform-changes.md");
    }

    @Override
    public boolean enabledByDefault() {
        return false;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        // Per review feedback: Use RuntimeDetector.detectFuseVersion()
        String version = RuntimeDetector.detectFuseVersion(graph);
        return version.equals("unknown") ? Optional.empty() : Optional.of(version);
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectory(
                graph, org.apache.camel.kit.graph.model.NodeType.CAMEL_ROUTE);
    }
}
