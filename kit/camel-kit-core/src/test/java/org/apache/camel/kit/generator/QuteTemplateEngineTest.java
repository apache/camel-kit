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
package org.apache.camel.kit.generator;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QuteTemplateEngineTest {

    private QuteTemplateEngine engine;

    @BeforeEach
    void setUp() {
        engine = new QuteTemplateEngine();
    }

    @Test
    void substitutesVariables() {
        String result = engine.render("test-templates/simple.md",
                Map.of("COMMAND_PREFIX", "camel-kit"));
        assertTrue(result.contains("camel-kit graph stats"));
        assertFalse(result.contains("{COMMAND_PREFIX}"));
    }

    @Test
    void evaluatesConditionals() {
        String bobResult = engine.render("test-templates/conditional.md",
                Map.of("agent", "bob"));
        assertTrue(bobResult.contains("Switch to camel-brainstorm-mode"));
        assertFalse(bobResult.contains("Invoke the camel-brainstorm skill"));

        String claudeResult = engine.render("test-templates/conditional.md",
                Map.of("agent", "claude"));
        assertTrue(claudeResult.contains("Invoke the camel-brainstorm skill"));
        assertFalse(claudeResult.contains("Switch to camel-brainstorm-mode"));
    }

    @Test
    void throwsOnMissingTemplate() {
        assertThrows(RuntimeException.class,
                () -> engine.render("test-templates/nonexistent.md", Map.of()));
    }
}
