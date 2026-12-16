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
import java.nio.file.Path;
import org.apache.camel.kit.knowledge.schema.KnowledgeDocument;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.FSDirectory;

public class FixtureIndex {
    public static void main(String[] args) throws Exception {
        try (var directory = FSDirectory.open(Path.of(args[0]));
             var writer = new IndexWriter(directory, new IndexWriterConfig(new StandardAnalyzer()))) {
            writer.addDocument(new KnowledgeDocument("runtime-canary", "apache_camel")
                    .source("local-canary").docType("guide").sourceVersion("4.22")
                    .sectionTitle("Apache Camel timer component")
                    .content("The Apache Camel timer component generates periodic messages. "
                            + "Use a timer endpoint to trigger a route at regular intervals. "
                            + "The period option configures the interval between generated messages.")
                    .build());
        }
    }
}
