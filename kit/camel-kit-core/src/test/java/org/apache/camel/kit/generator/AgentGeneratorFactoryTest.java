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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AgentGeneratorFactoryTest {

    @Test
    void bob2ReturnsBob2Generator() {
        assertInstanceOf(Bob2Generator.class, AgentGeneratorFactory.create("bob2"));
    }

    @Test
    void claudeReturnsClaudeGenerator() {
        assertInstanceOf(ClaudeGenerator.class, AgentGeneratorFactory.create("claude"));
    }

    @Test
    void codexReturnsCodexGenerator() {
        assertInstanceOf(CodexGenerator.class, AgentGeneratorFactory.create("codex"));
    }

    @Test
    void copilotReturnsCopilotGenerator() {
        assertInstanceOf(CopilotGenerator.class, AgentGeneratorFactory.create("copilot"));
    }

    @Test
    void antigravityReturnsAntigravityGenerator() {
        assertInstanceOf(AntigravityGenerator.class, AgentGeneratorFactory.create("antigravity"));
    }

    @Test
    void qwenReturnsQwenGenerator() {
        assertInstanceOf(QwenGenerator.class, AgentGeneratorFactory.create("qwen"));
    }

    @Test
    void opencodeReturnsOpenCodeGenerator() {
        assertInstanceOf(OpenCodeGenerator.class, AgentGeneratorFactory.create("opencode"));
    }

    @Test
    void piReturnsPiGenerator() {
        assertInstanceOf(PiGenerator.class, AgentGeneratorFactory.create("pi"));
    }

    @Test
    void unknownAgentFailsFast() {
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> AgentGeneratorFactory.create("unknown-agent"));

        assertEquals("Unsupported agent: unknown-agent", thrown.getMessage());
    }
}
