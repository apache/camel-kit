package org.apache.camel.kit.knowledge.mcp;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.knowledge.schema.KnowledgeFields;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

/**
 * Shared test utilities for creating and reading minimal valid Lucene indexes for test fixtures.
 */
public final class LuceneTestFixtures {

    private LuceneTestFixtures() {
    }

    /**
     * Creates a minimal valid Lucene index with a marker field for test verification.
     *
     * @param indexDir directory to create the index in
     * @param marker   marker value to store in the index
     */
    public static void createMinimalIndex(Path indexDir, String marker) throws Exception {
        createMinimalIndex(indexDir, marker, null);
    }

    static void createMinimalIndex(Path indexDir, String marker, String collectionId) throws Exception {
        Files.createDirectories(indexDir);
        try (Directory directory = FSDirectory.open(indexDir);
             IndexWriter writer = new IndexWriter(directory, new IndexWriterConfig())) {
            Document doc = new Document();
            doc.add(new StringField("marker", marker, Field.Store.YES));
            writer.addDocument(doc);
            if (collectionId != null) {
                Document metadata = new Document();
                metadata.add(new StringField(KnowledgeFields.ID, KnowledgeFields.INDEX_META_ID, Field.Store.YES));
                metadata.add(new StringField(KnowledgeFields.COLLECTION_ID, collectionId, Field.Store.YES));
                writer.addDocument(metadata);
            }
        }
    }

    /**
     * Reads the marker field from a Lucene index for test verification.
     *
     * @param  indexDir directory containing the Lucene index
     * @return          the marker value
     */
    public static String readMarker(Path indexDir) throws Exception {
        Directory directory = FSDirectory.open(indexDir);
        try (DirectoryReader reader = DirectoryReader.open(directory)) {
            Document doc = reader.storedFields().document(0);
            return doc.get("marker");
        } finally {
            directory.close();
        }
    }
}
