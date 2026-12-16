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
        return graph.findByType(NodeType.CONFIG_PROPERTY).stream()
                .map(GraphNode::properties).anyMatch(RuntimeDetector::isFuseEvidence)
                || hasFuseBom(graph);
    }

    /** Whether a version-evidence, managed or parent node declares Fuse (a Fuse BOM or a Fuse Camel version). */
    public static boolean isFuseEvidence(java.util.Map<String, String> fields) {
        if (isFuseBomCoordinates(fields.getOrDefault("groupId", ""), fields.getOrDefault("artifactId", ""))) {
            return true;
        }
        return ("camel-version-evidence".equals(fields.get("kind"))
                || "camel-starter-version-evidence".equals(fields.get("kind")))
                && isFuseCamelVersion(fields.get("version"))
                || "camel.version".equals(fields.get("name")) && isFuseCamelVersion(fields.get("value"));
    }

    /**
     * Fuse Camel versions: {@code .fuse-} qualifiers, or {@code .redhat-} on Camel 2.x (Red Hat Camel 3.x is not Fuse).
     */
    public static boolean isFuseCamelVersion(String version) {
        return version != null && (version.contains("fuse") || version.contains("redhat") && version.startsWith("2."));
    }

    /** Camel 2.x/3.x without a Red Hat or Fuse qualifier. */
    public static boolean isLegacyUpstreamCamelVersion(String version) {
        return version != null && !version.contains("redhat") && !version.contains("fuse")
                && (version.startsWith("2.") || version.startsWith("3."));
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

    public static boolean isFuseBomCoordinates(String groupId, String artifactId) {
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
        return graph.findByType(NodeType.CONFIG_PROPERTY).stream()
                .map(GraphNode::properties)
                .filter(RuntimeDetector::isFuseEvidence)
                .map(RuntimeDetector::detectFuseEvidenceVersion)
                .filter(version -> !"unknown".equals(version))
                .findFirst().orElse("unknown");
    }

    /** Version from one POM-scoped Fuse BOM or Camel-version evidence node. */
    public static String detectFuseEvidenceVersion(java.util.Map<String, String> fields) {
        String version = fields.getOrDefault("version", fields.get("value"));
        if (isFuseBomCoordinates(fields.getOrDefault("groupId", ""), fields.getOrDefault("artifactId", ""))) {
            if (version != null && !version.isBlank() && !"managed".equals(version) && !version.contains("${")) {
                return version;
            }
            return "7.x";
        }
        if (("camel-version-evidence".equals(fields.get("kind"))
                || "camel-starter-version-evidence".equals(fields.get("kind"))
                || "camel.version".equals(fields.get("name")))
                && isFuseCamelVersion(version)) {
            if (version.contains("fuse-7") || version.startsWith("2.23") || version.startsWith("2.24")
                    || version.startsWith("2.21")) {
                return "7.x";
            }
            return "6.x";
        }
        return "unknown";
    }

}
