package org.apache.camel.kit.graph;

import org.apache.camel.kit.graph.model.GraphNode;
import org.apache.camel.kit.graph.model.NodeType;

public final class RuntimeDetector {

    private RuntimeDetector() {
    }

    public static String detect(ProjectGraph graph) {
        for (GraphNode artifact : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String artifactId = artifact.properties().getOrDefault("artifactId", "");
            if (artifactId.startsWith("camel-spring-boot")) {
                return "spring-boot";
            }
            if (artifactId.startsWith("camel-quarkus")) {
                return "quarkus";
            }
            if ("camel-blueprint".equals(artifactId)) {
                return "karaf";
            }
        }
        return "main";
    }

    public static String findMavenProperty(ProjectGraph graph, String propertyName) {
        var node = graph.getNode("maven-property:" + propertyName);
        if (node != null) {
            String value = node.properties().get("value");
            if (value != null && !value.isEmpty() && !value.contains("${")) {
                return value;
            }
        }
        return null;
    }

    public static String findArtifactVersion(ProjectGraph graph, String groupId, String artifactId) {
        String nodeId = "maven:" + groupId + ":" + artifactId;
        var node = graph.getNode(nodeId);
        if (node != null) {
            String version = node.properties().get("version");
            if (version != null && !"managed".equals(version) && !"unknown".equals(version)
                    && !version.contains("${")) {
                return version;
            }
        }
        return null;
    }

    public static String findManagedArtifactVersion(ProjectGraph graph, String groupId, String artifactId) {
        for (GraphNode node : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            String kind = node.properties().get("kind");
            if ("managed".equals(kind) || "parent".equals(kind)) {
                if (groupId.equals(node.properties().get("groupId"))
                        && artifactId.equals(node.properties().get("artifactId"))) {
                    String version = node.properties().get("version");
                    if (version != null && !"managed".equals(version) && !"unknown".equals(version)
                            && !version.contains("${")) {
                        return version;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Detect if the project uses Red Hat Fuse (6.x or 7.x).
     *
     * @param  graph Project graph
     * @return       true if Fuse BOM or Fuse-specific artifacts/versions are present
     */
    public static boolean isFuseProject(ProjectGraph graph) {
        if (hasFuseBom(graph)) {
            return true;
        }

        // Check for Fuse-specific Camel version qualifiers (e.g. 2.23.2.fuse-*, 2.x.redhat-*)
        String camelVersion = findMavenProperty(graph, "camel.version");
        if (camelVersion == null) {
            camelVersion = findArtifactVersion(graph, "org.apache.camel", "camel-core");
        }

        if (camelVersion != null) {
            if (camelVersion.contains("fuse")) {
                return true;
            }
            if (camelVersion.contains("redhat") && camelVersion.startsWith("2.")) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasFuseBom(ProjectGraph graph) {
        for (GraphNode node : graph.findByType(NodeType.CONFIG_PROPERTY)) {
            String kind = node.properties().get("kind");
            if ("managed".equals(kind) || "parent".equals(kind)) {
                String groupId = node.properties().getOrDefault("groupId", "");
                String artifactId = node.properties().getOrDefault("artifactId", "");
                if (isFuseBomCoordinates(groupId, artifactId)) {
                    return true;
                }
            }
        }
        for (GraphNode node : graph.findByType(NodeType.MAVEN_ARTIFACT)) {
            String groupId = node.properties().getOrDefault("groupId", "");
            String artifactId = node.properties().getOrDefault("artifactId", "");
            if (isFuseBomCoordinates(groupId, artifactId)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFuseBomCoordinates(String groupId, String artifactId) {
        return ("org.jboss.redhat-fuse".equals(groupId) && "fuse-springboot-bom".equals(artifactId))
                || ("org.jboss.fuse".equals(groupId) && artifactId.contains("bom"))
                || ("org.jboss.fuse.bom".equals(groupId))
                || ("org.jboss.redhat-fuse".equals(groupId) && artifactId.contains("bom"));
    }

    /**
     * Detect the Fuse version from BOM or Camel version qualifier.
     *
     * @param  graph Project graph
     * @return       Fuse version (e.g., "7.11.0", "7.x", "6.x") or "unknown"
     */
    public static String detectFuseVersion(ProjectGraph graph) {
        // Check for explicit Fuse BOM version in managed artifacts or direct artifacts
        String fuseBomVersion = findManagedArtifactVersion(graph, "org.jboss.redhat-fuse", "fuse-springboot-bom");
        if (fuseBomVersion == null) {
            fuseBomVersion = findArtifactVersion(graph, "org.jboss.redhat-fuse", "fuse-springboot-bom");
        }
        if (fuseBomVersion != null) {
            return fuseBomVersion;
        }

        // Infer from Camel version
        String camelVersion = findMavenProperty(graph, "camel.version");
        if (camelVersion == null) {
            camelVersion = findArtifactVersion(graph, "org.apache.camel", "camel-core");
        }

        if (camelVersion != null) {
            if (camelVersion.contains("fuse-7") || camelVersion.startsWith("2.23") || camelVersion.startsWith("2.24")
                    || camelVersion.startsWith("2.21")) {
                return "7.x";
            } else if (camelVersion.startsWith("2.")) {
                return "6.x";
            }
        }

        return hasFuseBom(graph) ? "7.x" : "unknown";
    }
}
