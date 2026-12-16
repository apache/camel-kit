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
package org.apache.camel.kit.ship.worker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.apache.camel.kit.ship.security.ProjectEvidenceFiles;
import org.apache.camel.kit.ship.security.ProjectSnapshot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChangedWorkspaceSecretScannerTest {

    @TempDir
    Path directory;

    @Test
    void reportsKnownSecretsOnlyInChangedMaterialFiles() throws Exception {
        Path baselineRoot = Files.createDirectory(directory.resolve("baseline"));
        Files.writeString(baselineRoot.resolve("unchanged.txt"), "token-12345678");
        Files.writeString(baselineRoot.resolve("changed.txt"), "safe");
        ProjectSnapshot baseline = ProjectEvidenceFiles.captureStaged(baselineRoot);

        Path candidateRoot = Files.createDirectory(directory.resolve("candidate"));
        Files.writeString(candidateRoot.resolve("unchanged.txt"), "token-12345678");
        Files.writeString(candidateRoot.resolve("changed.txt"), "prefix token-12345678 suffix");
        Files.writeString(candidateRoot.resolve("short.txt"), "0");
        ProjectSnapshot candidate = ProjectEvidenceFiles.captureStaged(candidateRoot);

        assertEquals(
                java.util.List.of("changed.txt"),
                ChangedWorkspaceSecretScanner.scan(
                        baseline,
                        candidate,
                        Map.of("API_TOKEN", "token-12345678", "AUTH", "0")));
    }

    @Test
    void acceptsChangedFilesWhenNoKnownSecretIsPresent() throws Exception {
        Path baselineRoot = Files.createDirectory(directory.resolve("baseline"));
        Files.writeString(baselineRoot.resolve("route.yaml"), "from: direct:old");
        ProjectSnapshot baseline = ProjectEvidenceFiles.captureStaged(baselineRoot);

        Path candidateRoot = Files.createDirectory(directory.resolve("candidate"));
        Files.writeString(candidateRoot.resolve("route.yaml"), "from: direct:new");
        ProjectSnapshot candidate = ProjectEvidenceFiles.captureStaged(candidateRoot);

        assertEquals(
                java.util.List.of(),
                ChangedWorkspaceSecretScanner.scan(
                        baseline, candidate, Map.of("API_TOKEN", "token-12345678")));
    }
}
