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
package org.apache.camel.kit.output;

/**
 * Abstraction for console output (following Camel JBang pattern).
 */
public interface Printer {
    void println();

    void println(String line);

    void print(String output);

    default void printErr(String message) {
        System.err.println(message);
    }

    /** No-op implementation that discards all output (used in silent mode). */
    static Printer noop() {
        return new Printer() {
            @Override
            public void println() {
            }

            @Override
            public void println(String line) {
            }

            @Override
            public void print(String output) {
            }

            @Override
            public void printErr(String message) {
            }
        };
    }
}
