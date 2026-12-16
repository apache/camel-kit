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

import java.util.List;

/** Bounded catalog usage shapes derived from the exact accepted route bytes. */
public final class CatalogUsageRecord {

    private CatalogUsageRecord() {
    }

    /** Static endpoint shape proven against one frozen component model. Values are deliberately not retained. */
    public record EndpointUsage(
            CatalogSubject component,
            int pathParameterCount,
            List<String> componentOptions,
            List<String> endpointOptions) {

        public EndpointUsage {
            componentOptions = componentOptions == null ? List.of() : List.copyOf(componentOptions);
            endpointOptions = endpointOptions == null ? List.of() : List.copyOf(endpointOptions);
        }
    }

    /** Exact direct dependency root accepted from the candidate POM. */
    public record RuntimeDependency(String groupId, String artifactId, String version, String scope) {

        public String coordinate() {
            return groupId + ':' + artifactId + ':' + version;
        }
    }
}
