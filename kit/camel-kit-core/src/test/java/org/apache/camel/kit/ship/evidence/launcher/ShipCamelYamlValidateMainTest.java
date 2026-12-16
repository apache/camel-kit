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
package org.apache.camel.kit.ship.evidence.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.kit.ship.ShipArtifactLimits;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShipCamelYamlValidateMainTest {

    @TempDir
    Path project;

    @Test
    void rejectsRoutesOverTheCanonicalByteLimitBeforeParsing() throws Exception {
        Path rejected = write("rejected.camel.yaml", padWithComment(
                validRoute(), ShipArtifactLimits.MAX_ROUTE_YAML_BYTES + 1));
        assertEquals(ShipArtifactLimits.MAX_ROUTE_YAML_BYTES + 1L, Files.size(rejected));
        IOException error = assertThrows(IOException.class, () -> ShipCamelYamlValidateMain.validate(
                project, List.of(rejected.toString())));
        assertEquals("YAML route is outside the accepted snapshot or unsafe: " + rejected, error.getMessage());
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(project.resolve(name), content, StandardCharsets.UTF_8);
    }

    private static String validRoute() {
        return """
                - route:
                    id: orders
                    from:
                      uri: direct:orders
                      steps:
                        - setBody:
                            simple: accepted-order
                """;
    }

    private static String padWithComment(String value, int bytes) {
        int padding = bytes - value.getBytes(StandardCharsets.UTF_8).length;
        if (padding < 2) {
            throw new IllegalArgumentException("Target byte size is too small");
        }
        return value + '#' + "x".repeat(padding - 2) + '\n';
    }
}
