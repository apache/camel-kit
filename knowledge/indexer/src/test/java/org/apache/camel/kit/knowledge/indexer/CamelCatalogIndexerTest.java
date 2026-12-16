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

import org.apache.camel.kit.knowledge.indexer.domain.DocumentChunk;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CamelCatalogIndexerTest {

    @Test
    void formatsComponentProperties() {
        String json
                = """
                        {
                            "component": {"name": "timer", "title": "Timer", "description": "Generate messages in specified intervals"},
                            "componentProperties": {},
                            "headers": {"CamelTimerFiredTime": {"constantName": "TIMER_FIRED_TIME", "description": "The fired time", "javaType": "java.util.Date"}},
                            "properties": {
                                "timerName": {"displayName": "Timer Name", "description": "The name of the timer", "type": "string", "required": true, "kind": "path"},
                                "delay": {"displayName": "Delay", "description": "Initial delay before first event", "type": "duration", "defaultValue": "1000", "required": false, "kind": "parameter"}
                            }
                        }
                        """;

        DocumentChunk chunk = CamelCatalogIndexer.buildComponentChunk(json, "4.18", "4.18.2");

        assertEquals("apache-camel-4.18-catalog-component-timer", chunk.id());
        assertEquals("catalog-component", chunk.docType());
        assertEquals("timer", chunk.component());
        assertTrue(chunk.content().contains("Timer Name"));
        assertTrue(chunk.content().contains("The name of the timer"));
        assertTrue(chunk.content().contains("CamelTimerFiredTime"));
    }

    @Test
    void formatsEipProperties() {
        String json
                = """
                        {
                            "model": {"name": "choice", "title": "Choice", "description": "Routes messages based on conditions"},
                            "properties": {
                                "when": {"displayName": "When", "description": "Conditional branch", "type": "object", "required": false},
                                "otherwise": {"displayName": "Otherwise", "description": "Default branch", "type": "object", "required": false}
                            }
                        }
                        """;

        DocumentChunk chunk = CamelCatalogIndexer.buildEipChunk(json, "4.18", "4.18.2");

        assertEquals("apache-camel-4.18-catalog-eip-choice", chunk.id());
        assertEquals("catalog-eip", chunk.docType());
        assertTrue(chunk.content().contains("Conditional branch"));
    }
}
