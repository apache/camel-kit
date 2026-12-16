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
package org.apache.camel.kit.service;

import org.apache.camel.kit.generator.ManagedFiles;

/**
 * Receives user-facing initialization events for command-layer rendering.
 */
public interface InitReporter {

    void mavenWrapperCreated(String mavenVersion);

    /** The project already has its own Maven wrapper, which was left untouched. */
    default void mavenWrapperPreserved() {
    }

    /** An existing shared file that Camel-Kit did not write was left untouched. */
    default void conflict(ManagedFiles.Change conflict) {
    }

    void graphBuilt(InitGraphSummary graph);

    void graphSkipped();

    void warning(InitWarning warning);

    static InitReporter noop() {
        return new InitReporter() {
            @Override
            public void mavenWrapperCreated(String mavenVersion) {
            }

            @Override
            public void graphBuilt(InitGraphSummary graph) {
            }

            @Override
            public void graphSkipped() {
            }

            @Override
            public void warning(InitWarning warning) {
            }
        };
    }
}
