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
package org.apache.camel.kit.config;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Generator strategies supported by agent descriptors.
 */
public enum AgentGeneratorStrategy {
    DEFAULT("default"),
    ANTIGRAVITY("antigravity"),
    BOB2("bob2"),
    CLAUDE("claude"),
    CODEX("codex"),
    COPILOT("copilot"),
    OPENCODE("opencode"),
    PI("pi"),
    QWEN("qwen");

    private final String descriptorValue;

    AgentGeneratorStrategy(String descriptorValue) {
        this.descriptorValue = descriptorValue;
    }

    public String descriptorValue() {
        return descriptorValue;
    }

    static AgentGeneratorStrategy fromDescriptorValue(String value, String source) {
        for (AgentGeneratorStrategy strategy : values()) {
            if (strategy.descriptorValue.equals(value)) {
                return strategy;
            }
        }
        throw new IllegalStateException(
                source + " has unsupported generatorStrategy '" + value
                                        + "'. Supported values: " + supportedValues());
    }

    private static String supportedValues() {
        return Arrays.stream(values())
                .map(AgentGeneratorStrategy::descriptorValue)
                .collect(Collectors.joining(", "));
    }
}
