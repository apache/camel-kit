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
package org.apache.camel.kit.command.pipeline;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.kit.command.CliCommand;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;

@CommandDefinition(name = "nextId", description = "Generate next sequential pipeline ID and create directory")
public class NextIdCommand extends CliCommand implements Runnable {

    private static final Pattern ID_PATTERN = Pattern.compile("^(\\d+)-.*$");
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    @Argument(required = true, index = "0",
              description = "Pipeline slug (lowercase alphanumeric with hyphens, e.g. 'order-processing')")
    String slug;

    Path baseDir = Path.of(".");

    @Override
    public Integer call() {
        run();
        return 0;
    }

    @Override
    public void run() {
        if (!SLUG_PATTERN.matcher(slug).matches()) {
            throw new IllegalArgumentException(
                    "Invalid slug: '" + slug
                                               + "'. Must be lowercase alphanumeric with hyphens (e.g. 'order-processing').");
        }

        Path docsDir = baseDir.resolve("docs/camel-kit");
        int maxId = 0;

        if (Files.isDirectory(docsDir)) {
            try (Stream<Path> entries = Files.list(docsDir)) {
                maxId = entries
                        .filter(Files::isDirectory)
                        .map(p -> p.getFileName().toString())
                        .map(ID_PATTERN::matcher)
                        .filter(Matcher::matches)
                        .mapToInt(m -> Integer.parseInt(m.group(1)))
                        .max()
                        .orElse(0);
            } catch (IOException e) {
                throw new RuntimeException("Error scanning docs/camel-kit: " + e.getMessage(), e);
            }
        }

        String pipelineId = String.format(Locale.ROOT, "%03d-%s", maxId + 1, slug);
        Path pipelineDir = docsDir.resolve(pipelineId);

        try {
            Files.createDirectories(pipelineDir);
        } catch (IOException e) {
            throw new RuntimeException("Error creating directory: " + e.getMessage(), e);
        }

        System.out.println(pipelineId);
    }
}
