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
package org.apache.camel.kit.knowledge.indexer.domain;

import java.io.IOException;
import java.util.List;

import org.apache.camel.kit.knowledge.schema.DomainMetadata;

/**
 * Defines a document domain — a collection of docs from a specific knowledge area. Each domain produces chunks that are
 * indexed together and served via a dedicated MCP tool.
 *
 * Implement this interface to add a new knowledge domain to the indexer.
 */
public interface DocumentDomain {

    /**
     * Metadata describing this domain (tool name, description, field capabilities). Stored in the Lucene index and used
     * by the MCP server for dynamic tool registration.
     */
    DomainMetadata metadata();

    /**
     * Fetch, parse, and chunk all documents for this domain. Called once during index build. May fetch docs from URLs
     * or local files.
     *
     * @return             list of document chunks ready for indexing
     * @throws IOException if fetching or parsing fails
     */
    List<DocumentChunk> buildChunks() throws IOException, InterruptedException;
}
