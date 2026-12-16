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
package org.apache.camel.kit.knowledge.mcp;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Configuration for knowledge index resolution. The index is distributed as a GitHub Release asset described by a small
 * JSON manifest; the MCP server downloads it once into a local cache and opens it in place.
 *
 * Resolution order: {@code path} (local dir, no network) → {@code url} manifest + local cache → classpath fallback.
 */
@ConfigMapping(prefix = "knowledge.index")
public interface IndexResolverConfig {

    /** Direct path to a Lucene index directory — used as-is, no download. Intended for dev, tests, air-gapped use. */
    Optional<String> path();

    /** Explicit manifest URL (https:// or file://), including existing standalone-repository manifests. */
    Optional<String> url();

    /** GitHub release discovery endpoint, used when no explicit manifest URL is configured. */
    @WithDefault("https://api.github.com/repos/apache/camel-kit/releases")
    String releasesUrl();

    /** Exact index version. When absent, discover the newest published version in the compatible format channel. */
    Optional<String> version();

    /** Local cache directory holding downloaded index versions. */
    @WithDefault("${user.home}/.camel-kit/knowledge-index")
    String cacheDir();

    /** Separate writable cache so older servers can never activate a Lucene 10 index. */
    Optional<String> v2CacheDir();

    /**
     * Collection ID to load. When absent, defaults to "apache-camel" for backward compatibility. Collection-specific
     * releases are tagged as: knowledge-index-v{format}-{collectionId}-{version}
     */
    @WithDefault("apache-camel")
    String collectionId();

    /**
     * Whether to allow fallback to default "apache-camel" collection when the requested collection is not found.
     * Default is false - missing required collection will fail with a clear error.
     */
    @WithDefault("false")
    boolean allowFallback();
}
