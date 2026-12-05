package org.apache.camel.kit.packs.mule;

import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.RuntimeDetector;
import org.apache.camel.kit.graph.adapter.mule.MuleGraphAdapter;
import org.apache.camel.kit.graph.model.GraphTypeAdapter;
import org.apache.camel.kit.packs.MigrationPack;

/**
 * Mule migration pack - handles MuleSoft Mule 3.x and 4.x to Apache Camel migration.
 *
 * This pack is responsible for: - Detecting Mule projects (3.x and 4.x) - Parsing Mule XML flows and DataWeave scripts
 * - Providing Mule→Camel component mappings - Version-specific migration rules
 *
 * Enabled by default per Issue #200 requirements.
 */
public class MuleMigrationPack implements MigrationPack {

    private final MuleGraphAdapter graphAdapter = new MuleGraphAdapter();

    @Override
    public String packId() {
        return "mule";
    }

    @Override
    public String displayName() {
        return "MuleSoft Mule Migration";
    }

    @Override
    public List<String> supportedVersions() {
        return List.of("3.x", "4.x");
    }

    @Override
    public double detectSource(ProjectGraph graph) {
        // Check for Mule-specific indicators
        double confidence = 0.0;

        // Check for Mule flows
        int flows = graph.findByType(MuleGraphAdapter.FLOW).size();
        if (flows > 0) {
            confidence += 0.5;
        }

        // Check for Mule dependencies in pom.xml
        String muleVersion = RuntimeDetector.findMavenProperty(graph, "mule.version");
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findMavenProperty(graph, "app.runtime");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule.runtime", "mule-core");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule", "mule-core");
        }

        if (muleVersion != null) {
            confidence += 0.5;
        }

        return Math.min(confidence, 1.0);
    }

    @Override
    public GraphTypeAdapter getGraphAdapter() {
        return graphAdapter;
    }

    @Override
    public List<String> getMigrationGuides() {
        // Per review feedback: Parsers registered via pack.yaml descriptor
        // See mule-migration-pack/src/main/resources/META-INF/camel-kit/packs/mule/pack.yaml
        return List.of(
                "skills/camel-migrate/guides/mulesoft-phase1.md",
                "skills/camel-migrate/guides/mulesoft-phase2.md",
                "skills/camel-migrate/guides/mule-component-mapping.md",
                "skills/camel-migrate/guides/mule-dataweave-conversion.md");
    }

    @Override
    public boolean enabledByDefault() {
        // Mule migration is enabled by default per Issue #200
        return true;
    }

    @Override
    public Optional<String> detectVersion(ProjectGraph graph) {
        String muleVersion = RuntimeDetector.findMavenProperty(graph, "mule.version");
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findMavenProperty(graph, "app.runtime");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule.runtime", "mule-core");
        }
        if (muleVersion == null) {
            muleVersion = RuntimeDetector.findArtifactVersion(graph, "org.mule", "mule-core");
        }

        if (muleVersion != null) {
            // Determine major version
            if (muleVersion.startsWith("3.")) {
                return Optional.of("3.x");
            } else if (muleVersion.startsWith("4.")) {
                return Optional.of("4.x");
            }
            return Optional.of(muleVersion);
        }

        return Optional.empty();
    }

    @Override
    public Optional<java.nio.file.Path> detectSourcePath(ProjectGraph graph) {
        return org.apache.camel.kit.packs.MigrationPackSelector.findEvidenceDirectory(
                graph, MuleGraphAdapter.FLOW);
    }
}
