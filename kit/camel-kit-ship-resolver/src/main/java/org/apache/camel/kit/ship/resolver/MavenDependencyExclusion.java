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

import java.util.Objects;
import java.util.regex.Pattern;

/** Exact or wildcard group/artifact exclusion on one direct dependency root. */
public record MavenDependencyExclusion(String groupId, String artifactId) {

    private static final Pattern SAFE_PART = Pattern.compile("[A-Za-z0-9_.-]+");

    public MavenDependencyExclusion {
        groupId = requirePattern(groupId, "groupId");
        artifactId = requirePattern(artifactId, "artifactId");
    }

    private static String requirePattern(String value, String label) {
        Objects.requireNonNull(value, label + " must not be null");
        if (!"*".equals(value)
                && (!SAFE_PART.matcher(value).matches()
                        || value.startsWith(".") || value.endsWith(".") || value.contains(".."))) {
            throw new IllegalArgumentException("Unsafe Maven dependency exclusion " + label);
        }
        return value;
    }
}
