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
package org.apache.camel.kit.ship.resolver;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Immutable Maven artifact coordinate owned by Camel Kit. */
public record MavenCoordinate(
        String groupId,
        String artifactId,
        String extension,
        String classifier,
        String version) {

    private static final Pattern SAFE_PART = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Pattern TIMESTAMPED_SNAPSHOT = Pattern.compile(".*-\\d{8}\\.\\d{6}-\\d+$");

    public MavenCoordinate {
        groupId = requirePart(groupId, "groupId");
        artifactId = requirePart(artifactId, "artifactId");
        extension = requirePart(extension, "extension");
        classifier = classifier == null ? "" : classifier;
        if (!classifier.isEmpty()) {
            classifier = requirePart(classifier, "classifier");
        }
        version = requirePart(version, "version");
        if (!isImmutableRelease(version)) {
            throw new IllegalArgumentException("Maven coordinate requires an immutable release version");
        }
    }

    public static MavenCoordinate jar(String groupId, String artifactId, String version) {
        return new MavenCoordinate(groupId, artifactId, "jar", "", version);
    }

    public static MavenCoordinate of(
            String groupId, String artifactId, String version, String extension) {
        return new MavenCoordinate(groupId, artifactId, extension, "", version);
    }

    public MavenCoordinate withExtension(String value) {
        return new MavenCoordinate(groupId, artifactId, value, classifier, version);
    }

    public String gav() {
        return groupId + ':' + artifactId + ':' + version;
    }

    public String resolverString() {
        return groupId + ':' + artifactId + ':' + extension
               + (classifier.isEmpty() ? "" : ':' + classifier) + ':' + version;
    }

    public String fileName() {
        return artifactId + '-' + version + (classifier.isEmpty() ? "" : '-' + classifier) + '.' + extension;
    }

    private static String requirePart(String value, String label) {
        Objects.requireNonNull(value, label + " must not be null");
        if (value.length() > 128 || !SAFE_PART.matcher(value).matches()
                || value.startsWith(".") || value.endsWith(".") || value.contains("..")) {
            throw new IllegalArgumentException("Unsafe Maven coordinate " + label);
        }
        return value;
    }

    private static boolean isImmutableRelease(String version) {
        String normalized = version.toUpperCase(Locale.ROOT);
        return !normalized.contains("SNAPSHOT")
                && !"LATEST".equals(normalized)
                && !"RELEASE".equals(normalized)
                && !TIMESTAMPED_SNAPSHOT.matcher(version).matches();
    }
}
