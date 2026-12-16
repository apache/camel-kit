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
package org.apache.camel.kit.util;

import org.apache.camel.kit.output.Printer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PrerequisiteCheckerTest {

    @Test
    void checkDoesNotThrow() {
        assertDoesNotThrow(() -> PrerequisiteChecker.check(Printer.noop()));
    }

    @Test
    void missingCamelTestPluginHintDoesNotAdvertiseInternalVerifyCommand() {
        String hint = PrerequisiteChecker.missingCamelTestPluginHint();
        assertTrue(hint.contains("pinned Citrus JBang runner"));
        assertFalse(hint.contains("/camel-verify"));
    }

    @Test
    void parseJavaVersionModernFormat() {
        String output = "openjdk version \"21.0.3\" 2024-04-16 LTS\n"
                        + "OpenJDK Runtime Environment (build 21.0.3+9-LTS)\n"
                        + "OpenJDK 64-Bit Server VM (build 21.0.3+9-LTS, mixed mode, sharing)";
        assertEquals("21.0.3", PrerequisiteChecker.parseJavaVersion(output));
    }

    @Test
    void parseJavaVersionOldFormat() {
        String output = "java version \"1.8.0_401\"";
        assertEquals("1.8.0_401", PrerequisiteChecker.parseJavaVersion(output));
    }

    @Test
    void parseMajorVersionModern() {
        assertEquals(21, PrerequisiteChecker.parseMajorVersion("21.0.3"));
        assertEquals(17, PrerequisiteChecker.parseMajorVersion("17.0.1"));
    }

    @Test
    void parseMajorVersionOldStyle() {
        assertEquals(8, PrerequisiteChecker.parseMajorVersion("1.8.0_401"));
    }

    @Test
    void parseJavaVersionReturnsNullOnGarbage() {
        assertNull(PrerequisiteChecker.parseJavaVersion("not a version string"));
    }
}
