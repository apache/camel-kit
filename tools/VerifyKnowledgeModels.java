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
import org.apache.camel.kit.knowledge.embedding.OnnxEmbeddingProvider;
import org.apache.camel.kit.knowledge.embedding.OnnxReranker;

/** Exercise both native models using only the distributed Knowledge runner on the classpath. */
public class VerifyKnowledgeModels {
    public static void main(String[] args) {
        String query = "What does the Camel timer component do?";
        float[] embedding = new OnnxEmbeddingProvider().embed(query);
        double squaredNorm = 0;
        for (float value : embedding) {
            squaredNorm += value * value;
        }
        if (embedding.length != OnnxEmbeddingProvider.DIMENSIONS || !(Math.abs(squaredNorm - 1) < 0.001)) {
            throw new AssertionError("Invalid embedding: dimensions=" + embedding.length
                    + ", squared norm=" + squaredNorm);
        }

        OnnxReranker reranker = new OnnxReranker();
        float relevant = reranker.score(query, "The Apache Camel timer component sends periodic messages.");
        float unrelated = reranker.score(query, "Potatoes grow underground.");
        if (!(relevant > unrelated && relevant <= 1 && unrelated >= 0)) {
            throw new AssertionError("Unexpected reranker scores: relevant=" + relevant + ", unrelated=" + unrelated);
        }
        System.out.println("Knowledge embedding and reranking passed on " + System.getProperty("os.name")
                + " " + System.getProperty("os.arch"));
    }
}
