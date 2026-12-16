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
package org.apache.camel.kit.knowledge.embedding;

/**
 * Provides text-to-vector embeddings for semantic search.
 */
public interface EmbeddingProvider {

    /**
     * Embed a text string into a dense vector.
     *
     * @param  text the text to embed
     * @return      float array of embedding dimensions
     */
    float[] embed(String text);

    /**
     * @return the number of dimensions in the embedding vector
     */
    int dimensions();

    /**
     * Stable identifier of the underlying model. Stamped into the index at build time and compared at query time —
     * vectors from different models are silently incompatible even when dimensions match.
     */
    default String modelId() {
        return "unknown";
    }
}
