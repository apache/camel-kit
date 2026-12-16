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
package org.apache.camel.kit.graph.parser;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MavenPropertiesTest {

    @Test
    void interpolatesWholeAndPartialReferences() {
        Map<String, String> properties = Map.of("boot.release", "2.7.6", "boot.patch", "6", "camel", "4.22.1");

        assertEquals("4.22.1", MavenProperties.interpolate("${camel}", properties::get));
        assertEquals("2.7.6", MavenProperties.interpolate("2.7.${boot.patch}", properties::get));
        assertEquals("2.7.6-4.22.1", MavenProperties.interpolate("${boot.release}-${camel}", properties::get));
        assertEquals("4.22.1", MavenProperties.interpolate("4.22.1", properties::get));
        assertNull(MavenProperties.interpolate(null, properties::get));
    }

    @Test
    void followsAChainAndLeavesAnUndefinedReferenceAsWritten() {
        Map<String, String> properties = Map.of("outer", "${inner}", "inner", "2.7.6");

        assertEquals("2.7.6", MavenProperties.interpolate("${outer}", properties::get));
        assertEquals("${absent}", MavenProperties.interpolate("${absent}", properties::get));
        assertEquals("2.7.6-${absent}", MavenProperties.interpolate("${inner}-${absent}", properties::get));
    }

    @Test
    void terminatesOnSelfReferenceAndUnbalancedText() {
        assertEquals("${loop}", MavenProperties.interpolate("${loop}", Map.of("loop", "${loop}")::get));
        assertEquals("${a", MavenProperties.interpolate("${a", Map.of("a", "x")::get));
        assertNotNull(MavenProperties.interpolate("${ping}", Map.of("ping", "${pong}", "pong", "${ping}")::get));
    }

    @Test
    void treatsARunawayExpansionAsUnresolved() {
        // Each pass squares the value, so a handful of passes would allocate megabytes without a size bound.
        Map<String, String> doubling = Map.of(
                "a", "${b}${b}", "b", "${c}${c}", "c", "${d}${d}", "d", "${e}${e}",
                "e", "${f}${f}", "f", "${g}${g}", "g", "${h}${h}", "h", "x".repeat(256));

        assertNull(MavenProperties.interpolate("${a}", doubling::get),
                "A value that expands past the size bound must be reported as unresolved");
    }

    @Test
    void keepsAValueThatStaysWithinTheBound() {
        Map<String, String> properties = Map.of("chunk", "y".repeat(1000));

        assertEquals("y".repeat(1000), MavenProperties.interpolate("${chunk}", properties::get));
    }
}
