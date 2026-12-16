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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.camel.kit.ship.security.ProjectEvidenceFiles;
import org.apache.camel.kit.ship.security.ProjectSnapshot;
import org.apache.camel.kit.ship.security.ProjectSnapshot.FileEntry;
import org.apache.camel.kit.ship.security.ShipTreePolicy.Classification;

/** Rejects known environment secrets introduced into material workspace files. */
public final class ChangedWorkspaceSecretScanner {

    private static final int MIN_SECRET_LENGTH = 8;

    private ChangedWorkspaceSecretScanner() {
    }

    public static List<String> scan(
            ProjectSnapshot baseline,
            ProjectSnapshot candidate,
            Map<String, String> environment)
            throws IOException {
        // Exact UTF-8 matches are the intentional local leak floor; encoded transformations are not detected.
        Objects.requireNonNull(baseline, "baseline");
        Objects.requireNonNull(candidate, "candidate");
        List<byte[]> secrets = sensitiveValues(environment);
        if (secrets.isEmpty()) {
            return List.of();
        }

        Path root = Path.of(candidate.root());
        List<String> findings = new ArrayList<>();
        for (Map.Entry<String, FileEntry> entry : candidate.files().entrySet()) {
            String path = entry.getKey();
            FileEntry file = entry.getValue();
            FileEntry previous = baseline.files().get(path);
            if (file.classification() != Classification.MATERIAL
                    || file.size() == 0
                    || (previous != null && previous.digest().equals(file.digest()))) {
                continue;
            }
            byte[] content = ProjectEvidenceFiles.readMaterial(
                    root, path, Math.toIntExact(file.size()));
            if (secrets.stream().anyMatch(secret -> contains(content, secret))) {
                findings.add(path);
            }
        }
        return List.copyOf(findings);
    }

    /** Checks exact UTF-8 content with the same environment policy as workspace promotion. */
    public static boolean containsSensitiveValue(
            byte[] content, Map<String, String> environment) {
        Objects.requireNonNull(content, "content");
        return sensitiveValues(environment).stream()
                .anyMatch(secret -> contains(content, secret));
    }

    private static List<byte[]> sensitiveValues(Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        return environment.entrySet().stream()
                .filter(entry -> LocalCommandRunner.isSensitiveEnvironmentValue(
                        entry.getKey(), entry.getValue()))
                .map(Map.Entry::getValue)
                .filter(value -> value.length() >= MIN_SECRET_LENGTH)
                .distinct()
                .map(value -> value.getBytes(StandardCharsets.UTF_8))
                .toList();
    }

    private static boolean contains(byte[] content, byte[] secret) {
        outer : for (int offset = 0; offset <= content.length - secret.length; offset++) {
            for (int index = 0; index < secret.length; index++) {
                if (content[offset + index] != secret[index]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
