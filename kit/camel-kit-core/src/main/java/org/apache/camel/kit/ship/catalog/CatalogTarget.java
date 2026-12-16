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
package org.apache.camel.kit.ship.catalog;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Exact immutable runtime tuple whose catalog bytes are being snapshotted. */
public record CatalogTarget(
        String runtime,
        String camelVersion,
        String platformVersion,
        String springBootVersion) {

    private static final Pattern SAFE_VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}");
    private static final Pattern TIMESTAMPED_SNAPSHOT = Pattern.compile(".*-\\d{8}\\.\\d{6}-\\d+$");

    public CatalogTarget {
        if (runtime == null || !Set.of("main", "spring-boot", "quarkus").contains(runtime)) {
            throw new IllegalArgumentException("Unsupported catalog runtime");
        }
        requireRelease(camelVersion, "Camel");
        if (platformVersion != null) {
            requireRelease(platformVersion, "platform");
        }
        if (springBootVersion != null) {
            requireRelease(springBootVersion, "Spring Boot");
        }
        switch (runtime) {
            case "main" -> {
                if (platformVersion != null || springBootVersion != null) {
                    throw new IllegalArgumentException("Camel Main catalog target accepts only camelVersion");
                }
            }
            case "spring-boot" -> {
                if (platformVersion == null || springBootVersion == null) {
                    throw new IllegalArgumentException(
                            "Spring Boot catalog target requires platformVersion and springBootVersion");
                }
            }
            case "quarkus" -> {
                if (platformVersion == null || springBootVersion != null) {
                    throw new IllegalArgumentException(
                            "Quarkus catalog target requires platformVersion and forbids springBootVersion");
                }
            }
            default -> throw new IllegalStateException("Unexpected catalog runtime");
        }
    }

    private static void requireRelease(String version, String label) {
        if (version == null || !SAFE_VERSION.matcher(version).matches()
                || version.startsWith(".") || version.endsWith(".") || version.contains("..")) {
            throw new IllegalArgumentException(label + " catalog version is invalid");
        }
        String normalized = version.toUpperCase(Locale.ROOT);
        if (normalized.contains("SNAPSHOT") || "LATEST".equals(normalized) || "RELEASE".equals(normalized)
                || TIMESTAMPED_SNAPSHOT.matcher(version).matches()) {
            throw new IllegalArgumentException(label + " catalog version must be an immutable release");
        }
    }
}
