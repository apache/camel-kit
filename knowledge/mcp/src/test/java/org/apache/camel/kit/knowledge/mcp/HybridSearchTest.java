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

import java.util.List;

import org.apache.camel.kit.knowledge.embedding.OnnxEmbeddingProvider;
import org.apache.camel.kit.knowledge.schema.KnowledgeDocument;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests hybrid BM25 + vector search. Requires model.onnx on classpath — skipped if not available.
 */
@EnabledIf("modelExists")
class HybridSearchTest {

    private static IndexSearcher searcher;
    private static OnnxEmbeddingProvider embeddingProvider;

    static boolean modelExists() {
        return HybridSearchTest.class.getClassLoader()
                .getResource("models/model_quantized.onnx")
               != null;
    }

    @BeforeAll
    static void setUp() throws Exception {
        embeddingProvider = new OnnxEmbeddingProvider();

        // Build a small in-memory index with embeddings
        Directory dir = new ByteBuffersDirectory();
        try (IndexWriter writer = new IndexWriter(dir, new IndexWriterConfig(new StandardAnalyzer()))) {
            addDoc(writer, "doc1", "apache_camel", "http4 renamed to http",
                    "The http4 component was renamed to http in Apache Camel 3.0. Update all URIs.");
            addDoc(writer, "doc2", "apache_camel", "netty4 renamed to netty",
                    "The netty4 component was renamed to netty in Apache Camel 3.0.");
            addDoc(writer, "doc3", "apache_camel", "JMS configuration guide",
                    "Configure ActiveMQ broker URL and connection pooling for message queues.");
            writer.commit();
        }

        searcher = new IndexSearcher(DirectoryReader.open(dir));
    }

    private static void addDoc(
            IndexWriter writer, String id, String domain,
            String title, String content)
            throws Exception {
        float[] embedding = embeddingProvider.embed(title + " " + content);
        KnowledgeDocument doc = new KnowledgeDocument(id, domain)
                .source("test")
                .docType("test")
                .sectionTitle(title)
                .content(content)
                .embedding(embedding);
        writer.addDocument(doc.build());
    }

    @Test
    void keywordSearchFindsExactMatch() throws Exception {
        List<LuceneSearchService.SearchResult> results = LuceneSearchService.hybridSearch(searcher, embeddingProvider,
                "apache_camel", "http4 renamed", null, null, 10, 0.6f, 0.4f);
        assertFalse(results.isEmpty());
        assertEquals("doc1", results.get(0).id());
    }

    @Test
    void semanticSearchFindsByMeaning() throws Exception {
        List<LuceneSearchService.SearchResult> results = LuceneSearchService.hybridSearch(searcher, embeddingProvider,
                "apache_camel", "change HTTP library", null, null, 10, 0.6f, 0.4f);
        assertFalse(results.isEmpty(), "Semantic search should find results for paraphrased query");
        boolean foundHttp = results.stream().anyMatch(r -> r.id().equals("doc1"));
        assertTrue(foundHttp, "Should find http4 doc via semantic similarity");
    }

    @Test
    void semanticSearchFindsMessageQueueByParaphrase() throws Exception {
        List<LuceneSearchService.SearchResult> results = LuceneSearchService.hybridSearch(searcher, embeddingProvider,
                "apache_camel", "messaging system setup", null, null, 10, 0.6f, 0.4f);
        assertFalse(results.isEmpty());
        boolean foundJms = results.stream().anyMatch(r -> r.id().equals("doc3"));
        assertTrue(foundJms, "Should find JMS doc via semantic similarity to messaging");
    }
}
