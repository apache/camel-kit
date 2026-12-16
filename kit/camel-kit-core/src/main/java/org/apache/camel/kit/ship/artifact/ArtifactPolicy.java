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
package org.apache.camel.kit.ship.artifact;

import java.util.List;

/** Build and route constraints used by artifact and catalog validation. */
public record ArtifactPolicy(
        String runtime,
        String camelVersion,
        String platformVersion,
        String springBootVersion,
        String routeDsl,
        String expressionLanguage,
        String citrusVersion,
        List<String> citrusDependencies,
        ArtifactManifest.JavaPolicy javaPolicy,
        List<String> approvedJavaExceptions,
        List<RouteContract> routes,
        boolean citrusTestsRequired,
        boolean oneCitrusTestPerRoute) {

    public ArtifactPolicy {
        citrusDependencies = immutable(citrusDependencies);
        approvedJavaExceptions = immutable(approvedJavaExceptions);
        routes = immutable(routes);
    }

    public record RouteContract(String routeId, String routePath, String citrusTestPath) {
    }

    private static <T> List<T> immutable(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
