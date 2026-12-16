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
package org.apache.camel.kit.graph.model;

import java.util.Set;

/** A graph node type identifier. */
public record NodeType(String name) implements GraphType {
    public NodeType {
        GraphType.validate(name);
    }

    public static final NodeType CLASS = new NodeType("CLASS");
    public static final NodeType METHOD = new NodeType("METHOD");
    public static final NodeType FIELD = new NodeType("FIELD");
    public static final NodeType CAMEL_ROUTE = new NodeType("CAMEL_ROUTE");
    public static final NodeType CAMEL_ENDPOINT = new NodeType("CAMEL_ENDPOINT");
    public static final NodeType CAMEL_PROCESSOR = new NodeType("CAMEL_PROCESSOR");
    public static final NodeType MAVEN_ARTIFACT = new NodeType("MAVEN_ARTIFACT");
    public static final NodeType CONFIG_PROPERTY = new NodeType("CONFIG_PROPERTY");
    public static final NodeType RESOURCE_FILE = new NodeType("RESOURCE_FILE");

    public static final Set<NodeType> CORE = Set.of(CLASS, METHOD, FIELD, CAMEL_ROUTE, CAMEL_ENDPOINT, CAMEL_PROCESSOR,
            MAVEN_ARTIFACT, CONFIG_PROPERTY, RESOURCE_FILE);

    @Override
    public String toString() {
        return name;
    }
}
