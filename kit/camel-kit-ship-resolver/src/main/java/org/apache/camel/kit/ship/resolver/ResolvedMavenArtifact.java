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

import java.nio.file.Path;
import java.util.Objects;

/** Resolved artifact returned across the isolated resolver boundary. */
public record ResolvedMavenArtifact(MavenCoordinate coordinate, Path path) {

    public ResolvedMavenArtifact {
        Objects.requireNonNull(coordinate, "coordinate must not be null");
        path = Objects.requireNonNull(path, "path must not be null").toAbsolutePath().normalize();
    }

    @Override
    public String toString() {
        return "ResolvedMavenArtifact[coordinate=" + coordinate + ", path=<redacted>]";
    }
}
