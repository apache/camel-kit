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
package example;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.camel.kit.graph.ProjectGraph;
import org.apache.camel.kit.graph.parser.GraphParser;
import org.apache.camel.kit.graph.parser.MigrationParser;

public class LegacyFlowParser implements MigrationParser {
    private final List<String> warnings = new ArrayList<>();

    @Override
    public int apiVersion() {
        return API_VERSION;
    }

    @Override
    public Set<String> inputExtensions() {
        return Set.of("flow");
    }

    @Override
    public void parseFiles(Path root, List<Path> files, ProjectGraph fragment) {
        GraphParser.requireSafeFiles(root, files);
        for (Path file : files) {
            String source = GraphParser.relativeFileName(root, file);
            try {
                var flow = new LegacyGraphAdapter.Flow(new String(GraphParser.readSource(file), StandardCharsets.UTF_8).strip(), source);
                if (flow.name().isEmpty()) {
                    warnings.add("Missing flow name in " + source);
                    continue;
                }
                flow.addTo(fragment);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + source, e);
            }
        }
    }

    @Override
    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    @Override
    public void resetWarnings() {
        warnings.clear();
    }
}
