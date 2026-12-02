package org.apache.camel.kit.knowledge.mcp;

import java.nio.file.Path;
import java.util.List;

import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.SegmentInfos;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LuceneSearchServiceTest {

    @Test
    void searchesAnIndexWrittenByLucene9() throws Exception {
        // tools/FixtureIndex.java wrote this fixture with lucene-core 9.12.1.
        Path fixture = Path.of(getClass().getResource("/lucene-9.12.1/segments_1").toURI()).getParent();
        try (var dir = FSDirectory.open(fixture);
             var reader = DirectoryReader.open(dir)) {
            assertEquals(9, SegmentInfos.readLatestCommit(dir).getIndexCreatedVersionMajor());
            var results = LuceneSearchService.hybridSearch(new IndexSearcher(reader), null,
                    "apache_camel", "periodic", "4.22", null, 1, 1.0f, 0.0f);
            assertEquals(List.of("runtime-canary"),
                    results.stream().map(LuceneSearchService.SearchResult::id).toList());
        }
    }

    @Test
    void searchResultRecord() {
        var result = new LuceneSearchService.SearchResult(
                "id-1", "apache-camel", "component-migration",
                "2.x", "4.x", List.of("quarkus"), "http4 renamed", "http4 renamed to http", 12.5f);

        assertEquals("id-1", result.id());
        assertEquals("apache-camel", result.source());
        assertEquals(12.5f, result.score());
    }
}
