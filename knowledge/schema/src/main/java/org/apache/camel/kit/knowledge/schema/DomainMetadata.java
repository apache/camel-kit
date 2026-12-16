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
package org.apache.camel.kit.knowledge.schema;

/**
 * Metadata describing a document domain. Stored as JSON in the Lucene index and read by the MCP server to dynamically
 * register tools.
 */
public record DomainMetadata(
        String domainId,        // e.g., "apache_camel"
        String toolName,        // e.g., "camel_docs"
        String description,     // tool description for LLM
        boolean hasComponentField,  // whether docs have exact-match component field
        boolean hasVersionFields    // whether docs have source_version/target_version
) {
    /**
     * Create metadata for a migration domain (has component, version fields).
     */
    public static DomainMetadata migration(String domainId, String toolName, String description) {
        return new DomainMetadata(domainId, toolName, description, true, true);
    }

    /**
     * Create metadata for a general documentation domain (no component field).
     */
    public static DomainMetadata general(String domainId, String toolName, String description) {
        return new DomainMetadata(domainId, toolName, description, false, false);
    }
}
