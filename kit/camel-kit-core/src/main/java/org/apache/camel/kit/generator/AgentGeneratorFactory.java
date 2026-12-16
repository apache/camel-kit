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

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentGeneratorStrategy;
import org.apache.camel.kit.config.AgentRegistry;

public final class AgentGeneratorFactory {

    private AgentGeneratorFactory() {
    }

    public static AgentGenerator create(String agentName) {
        return switch (generatorStrategy(agentName)) {
            case ANTIGRAVITY -> new AntigravityGenerator();
            case BOB2 -> new Bob2Generator();
            case CLAUDE -> new ClaudeGenerator();
            case CODEX -> new CodexGenerator();
            case COPILOT -> new CopilotGenerator();
            case OPENCODE -> new OpenCodeGenerator();
            case PI -> new PiGenerator();
            case QWEN -> new QwenGenerator();
            case DEFAULT -> new DefaultGenerator();
        };
    }

    private static AgentGeneratorStrategy generatorStrategy(String agentName) {
        AgentDescriptor descriptor = AgentRegistry.descriptor(agentName);
        if (descriptor == null) {
            throw new IllegalArgumentException("Unsupported agent: " + agentName);
        }
        return descriptor.generatorStrategyType();
    }
}
