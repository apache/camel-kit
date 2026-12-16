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
package org.apache.camel.kit.graph;

import java.util.List;
import java.util.Objects;

public record ParserDiagnostic(
        String parserName,
        List<String> scannedFiles,
        List<String> skippedFiles,
        List<String> warnings,
        List<String> failures,
        boolean timedOut,
        int nodesProduced,
        int edgesProduced,
        long durationMillis) {

    public ParserDiagnostic {
        Objects.requireNonNull(parserName, "parserName");
        scannedFiles = List.copyOf(Objects.requireNonNull(scannedFiles, "scannedFiles"));
        skippedFiles = List.copyOf(Objects.requireNonNull(skippedFiles, "skippedFiles"));
        warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        failures = List.copyOf(Objects.requireNonNull(failures, "failures"));
        if (nodesProduced < 0) {
            throw new IllegalArgumentException("nodesProduced must be non-negative");
        }
        if (edgesProduced < 0) {
            throw new IllegalArgumentException("edgesProduced must be non-negative");
        }
        if (durationMillis < 0) {
            throw new IllegalArgumentException("durationMillis must be non-negative");
        }
    }

    public boolean successful() {
        return !timedOut && failures.isEmpty();
    }

    public String summary() {
        if (timedOut) {
            return parserName + " timed out after " + durationMillis + " ms";
        }
        if (!failures.isEmpty()) {
            return parserName + " failed: " + String.join("; ", failures);
        }
        if (!warnings.isEmpty()) {
            return parserName + " warned: " + String.join("; ", warnings);
        }
        return parserName + " scanned " + scannedFiles.size() + " files";
    }
}
