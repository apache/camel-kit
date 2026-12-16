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
package org.apache.camel.kit.knowledge.indexer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.kit.knowledge.indexer.domain.DocumentChunk;
import org.apache.camel.kit.knowledge.indexer.domain.DocumentDomain;
import org.apache.camel.kit.knowledge.schema.DomainMetadata;
import org.apache.camel.kit.knowledge.schema.KnowledgeFields;

import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests that custom documentation collections are properly isolated and identifiable. Verifies collection metadata,
 * source provenance, and that searches never return content from the wrong collection.
 */
class CollectionIsolationTest {

    @TempDir
    Path collectionA;

    @TempDir
    Path collectionB;

    /**
     * Test domain for FooIntegration collection with identifiable phrase.
     */
    static class FooIntegrationDomain implements DocumentDomain {
        @Override
        public DomainMetadata metadata() {
            return DomainMetadata.general("foo_integration", "foo_docs", "FooIntegration documentation");
        }

        @Override
        public List<DocumentChunk> buildChunks() {
            return List.of(
                    new DocumentChunk(
                            "foo-chunk-1", "foo-repo", "connector-doc",
                            null, null, null,
                            "FooIntegration Connectors",
                            "FooIntegration uses connectors to link systems. The FTP connector moves files."),
                    new DocumentChunk(
                            "foo-chunk-2", "foo-repo", "config-doc",
                            null, null, null,
                            "FooIntegration Configuration",
                            "Configure FooIntegration using YAML files. Set timeout: 30s for connectors."));
        }
    }

    /**
     * Test domain for BarPlatform collection with different identifiable phrase.
     */
    static class BarPlatformDomain implements DocumentDomain {
        @Override
        public DomainMetadata metadata() {
            return DomainMetadata.general("bar_platform", "bar_docs", "BarPlatform documentation");
        }

        @Override
        public List<DocumentChunk> buildChunks() {
            return List.of(
                    new DocumentChunk(
                            "bar-chunk-1", "bar-repo", "adapter-doc",
                            null, null, null,
                            "BarPlatform Adapters",
                            "BarPlatform uses adapters to integrate services. The HTTP adapter calls REST APIs."),
                    new DocumentChunk(
                            "bar-chunk-2", "bar-repo", "setup-doc",
                            null, null, null,
                            "BarPlatform Setup",
                            "Install BarPlatform using Docker. Run docker-compose up to start adapters."));
        }
    }

    @Test
    void collectionsAreIsolatedAndIdentifiable() throws IOException, InterruptedException {
        // Build collection A: FooIntegration
        IndexBuilder builderA = new IndexBuilder();
        int countA = builderA.buildWithCollectionMeta(
                collectionA,
                List.of(new FooIntegrationDomain()),
                "foo-integration",
                "1.0.0",
                "[{\"repo\":\"foo-repo\",\"version\":\"1.0\"}]");
        assertEquals(2, countA, "FooIntegration should have 2 chunks");

        // Build collection B: BarPlatform
        IndexBuilder builderB = new IndexBuilder();
        int countB = builderB.buildWithCollectionMeta(
                collectionB,
                List.of(new BarPlatformDomain()),
                "bar-platform",
                "2.5.0",
                "[{\"repo\":\"bar-repo\",\"version\":\"2.5\"}]");
        assertEquals(2, countB, "BarPlatform should have 2 chunks");

        // Verify collection A metadata and content
        try (IndexReader readerA = DirectoryReader.open(FSDirectory.open(collectionA))) {
            IndexSearcher searcherA = new IndexSearcher(readerA);

            // Check index metadata for collection A
            TopDocs metaHitsA = searcherA.search(
                    new TermQuery(new Term(KnowledgeFields.ID, KnowledgeFields.INDEX_META_ID)), 1);
            assertEquals(1, metaHitsA.totalHits.value(), "Collection A should have index metadata");
            Document metaDocA = searcherA.storedFields().document(metaHitsA.scoreDocs[0].doc);
            assertEquals("foo-integration", metaDocA.get(KnowledgeFields.COLLECTION_ID));
            assertEquals("1.0.0", metaDocA.get(KnowledgeFields.COLLECTION_VERSION));
            assertTrue(metaDocA.get(KnowledgeFields.COLLECTION_SOURCES).contains("foo-repo"));

            // Search for FooIntegration-specific phrase
            TopDocs fooHits = searcherA.search(
                    new TermQuery(new Term(KnowledgeFields.SOURCE, "foo-repo")), 10);
            assertEquals(2, fooHits.totalHits.value());

            // Verify source provenance in results
            Document fooDoc = searcherA.storedFields().document(fooHits.scoreDocs[0].doc);
            assertEquals("foo-repo", fooDoc.get(KnowledgeFields.SOURCE));
            String content = fooDoc.get(KnowledgeFields.CONTENT);
            assertTrue(content.contains("FooIntegration uses connectors")
                    || content.contains("Configure FooIntegration"),
                    "Content should be from FooIntegration collection");

            // Ensure BarPlatform content is NOT in collection A
            TopDocs barInAHits = searcherA.search(
                    new TermQuery(new Term(KnowledgeFields.SOURCE, "bar-repo")), 10);
            assertEquals(0, barInAHits.totalHits.value(),
                    "Collection A must not contain BarPlatform content");
        }

        // Verify collection B metadata and content
        try (IndexReader readerB = DirectoryReader.open(FSDirectory.open(collectionB))) {
            IndexSearcher searcherB = new IndexSearcher(readerB);

            // Check index metadata for collection B
            TopDocs metaHitsB = searcherB.search(
                    new TermQuery(new Term(KnowledgeFields.ID, KnowledgeFields.INDEX_META_ID)), 1);
            assertEquals(1, metaHitsB.totalHits.value(), "Collection B should have index metadata");
            Document metaDocB = searcherB.storedFields().document(metaHitsB.scoreDocs[0].doc);
            assertEquals("bar-platform", metaDocB.get(KnowledgeFields.COLLECTION_ID));
            assertEquals("2.5.0", metaDocB.get(KnowledgeFields.COLLECTION_VERSION));
            assertTrue(metaDocB.get(KnowledgeFields.COLLECTION_SOURCES).contains("bar-repo"));

            // Search for BarPlatform-specific phrase
            TopDocs barHits = searcherB.search(
                    new TermQuery(new Term(KnowledgeFields.SOURCE, "bar-repo")), 10);
            assertEquals(2, barHits.totalHits.value());

            // Verify source provenance in results
            Document barDoc = searcherB.storedFields().document(barHits.scoreDocs[0].doc);
            assertEquals("bar-repo", barDoc.get(KnowledgeFields.SOURCE));
            String content = barDoc.get(KnowledgeFields.CONTENT);
            assertTrue(content.contains("BarPlatform uses adapters")
                    || content.contains("Install BarPlatform"),
                    "Content should be from BarPlatform collection");

            // Ensure FooIntegration content is NOT in collection B
            TopDocs fooInBHits = searcherB.search(
                    new TermQuery(new Term(KnowledgeFields.SOURCE, "foo-repo")), 10);
            assertEquals(0, fooInBHits.totalHits.value(),
                    "Collection B must not contain FooIntegration content");
        }
    }

    @Test
    void identifiablePhrasesPinpointCollection() throws IOException, InterruptedException {
        // Build both collections
        IndexBuilder builderA = new IndexBuilder();
        builderA.buildWithCollectionMeta(
                collectionA,
                List.of(new FooIntegrationDomain()),
                "foo-integration",
                "1.0.0",
                "[{\"repo\":\"foo-repo\"}]");

        IndexBuilder builderB = new IndexBuilder();
        builderB.buildWithCollectionMeta(
                collectionB,
                List.of(new BarPlatformDomain()),
                "bar-platform",
                "2.5.0",
                "[{\"repo\":\"bar-repo\"}]");

        // Search collection A for its signature phrase
        try (IndexReader readerA = DirectoryReader.open(FSDirectory.open(collectionA))) {
            IndexSearcher searcherA = new IndexSearcher(readerA);
            TopDocs hits = searcherA.search(
                    new TermQuery(new Term(KnowledgeFields.DOMAIN, "foo_integration")), 10);
            assertTrue(hits.totalHits.value() > 0);
            Document doc = searcherA.storedFields().document(hits.scoreDocs[0].doc);
            String content = doc.get(KnowledgeFields.CONTENT);
            assertTrue(content.contains("connectors"), "FooIntegration uses connectors");
            assertFalse(content.contains("adapters"), "Should not find BarPlatform's adapters");
        }

        // Search collection B for its signature phrase
        try (IndexReader readerB = DirectoryReader.open(FSDirectory.open(collectionB))) {
            IndexSearcher searcherB = new IndexSearcher(readerB);
            TopDocs hits = searcherB.search(
                    new TermQuery(new Term(KnowledgeFields.DOMAIN, "bar_platform")), 10);
            assertTrue(hits.totalHits.value() > 0);
            Document doc = searcherB.storedFields().document(hits.scoreDocs[0].doc);
            String content = doc.get(KnowledgeFields.CONTENT);
            assertTrue(content.contains("adapters"), "BarPlatform uses adapters");
            assertFalse(content.contains("connectors"), "Should not find FooIntegration's connectors");
        }
    }
}
