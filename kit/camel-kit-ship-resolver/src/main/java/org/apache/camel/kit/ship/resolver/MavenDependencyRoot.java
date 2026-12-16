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

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * One direct Maven dependency and its transitive exclusions.
 *
 * <p>
 * Each root accepts at most {@value #MAX_EXCLUSIONS} unique exclusions.
 */
public record MavenDependencyRoot(
        MavenCoordinate coordinate,
        List<MavenDependencyExclusion> exclusions) {

    /** Fixed fail-closed ceiling for unique exclusions on one dependency root. */
    public static final int MAX_EXCLUSIONS = 16;

    public MavenDependencyRoot {
        Objects.requireNonNull(coordinate, "coordinate must not be null");
        if (!"jar".equals(coordinate.extension()) || !coordinate.classifier().isEmpty()) {
            throw new IllegalArgumentException("A dependency root must be an unclassified JAR");
        }
        exclusions = List.copyOf(Objects.requireNonNull(exclusions, "exclusions must not be null")).stream()
                .sorted(Comparator.comparing(MavenDependencyExclusion::groupId)
                        .thenComparing(MavenDependencyExclusion::artifactId))
                .toList();
        if (exclusions.size() > MAX_EXCLUSIONS || exclusions.stream().distinct().count() != exclusions.size()) {
            throw new IllegalArgumentException(
                    "A dependency root may contain at most " + MAX_EXCLUSIONS + " unique exclusions");
        }
    }

    public static MavenDependencyRoot jar(String groupId, String artifactId, String version) {
        return new MavenDependencyRoot(MavenCoordinate.jar(groupId, artifactId, version), List.of());
    }
}
