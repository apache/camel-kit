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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Registry of supported AI coding agents.
 */
public final class AgentRegistry {

    private static final Map<String, AgentDescriptor> DESCRIPTORS = AgentDescriptorLoader.loadDefault();
    private static final Map<String, AgentConfig> AGENTS = configsFrom(DESCRIPTORS);

    private AgentRegistry() {
        // Utility class
    }

    public static AgentConfig get(String name) {
        return AGENTS.get(name);
    }

    public static boolean contains(String name) {
        return AGENTS.containsKey(name);
    }

    public static String unsupportedAgentMessage(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "bob" -> "IBM Bob 1 support has been removed. Reinitialize with --ai bob2.";
            case "gemini" -> "Gemini support has been removed. Reinitialize with --ai antigravity.";
            default -> "Unknown agent '" + name + "'";
        };
    }

    public static Set<String> names() {
        return AGENTS.keySet();
    }

    public static Map<String, AgentConfig> all() {
        return AGENTS;
    }

    public static AgentDescriptor descriptor(String name) {
        return DESCRIPTORS.get(name);
    }

    public static Map<String, AgentDescriptor> descriptors() {
        return DESCRIPTORS;
    }

    private static Map<String, AgentConfig> configsFrom(Map<String, AgentDescriptor> descriptors) {
        Map<String, AgentConfig> configs = new LinkedHashMap<>();
        descriptors.forEach((name, descriptor) -> configs.put(name, descriptor.toAgentConfig()));
        return Collections.unmodifiableMap(configs);
    }
}
