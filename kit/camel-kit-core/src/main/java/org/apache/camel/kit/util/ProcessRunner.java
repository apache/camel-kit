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

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Runs short-lived external commands with timeout-bound output capture.
 */
public final class ProcessRunner {

    private ProcessRunner() {
        // Utility class
    }

    public static Result run(Duration timeout, String... command) {
        return run(null, timeout, command);
    }

    public static Result run(Path directory, Duration timeout, String... command) {
        return run(directory, timeout, java.util.Map.of(), command);
    }

    public static Result run(
            Path directory, Duration timeout, java.util.Map<String, String> environment, String... command) {
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(command, "command");

        Process process = null;
        try {
            if (Path.of(command[0]).getParent() == null && Path.of(command[0]).getRoot() == null) {
                var file = findOnPath(System.getenv("PATH"), command[0]);
                if (file.isEmpty())
                    return new Result(false, -1, "");
                command = command.clone();
                command[0] = file.get().toString();
            }
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.environment().putAll(environment);
            if (directory != null) {
                pb.directory(directory.toFile());
            }
            pb.redirectErrorStream(true);

            process = pb.start();
            Process runningProcess = process;
            StringBuffer output = new StringBuffer();
            Thread drainer = new Thread(() -> drain(runningProcess, output));
            drainer.setDaemon(true);
            drainer.start();

            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                return new Result(false, -1, output.toString().trim());
            }

            drainer.join(500);
            return new Result(true, process.exitValue(), output.toString().trim());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(false, -1, "");
        } catch (Exception e) {
            return new Result(false, -1, "");
        } finally {
            if (process != null && process.isAlive())
                stopProbe(process);
        }
    }

    private static void stopProbe(Process process) {
        List<ProcessHandle> children;
        try {
            children = process.descendants().toList();
        } catch (RuntimeException ignored) {
            // Some environments deny JVM process-table access, so descendants cannot be listed.
            children = List.of();
        } finally {
            // Stop the shim first so it cannot advance to its next command when a child exits.
            process.destroyForcibly();
        }
        children.forEach(ProcessHandle::destroyForcibly);
        var exits = Stream.concat(Stream.of(process.onExit()), children.stream().map(ProcessHandle::onExit))
                .toArray(CompletableFuture<?>[]::new);
        CompletableFuture.allOf(exits).completeOnTimeout(null, 1, TimeUnit.SECONDS).join();
    }

    public static Optional<Path> findOnPath(String searchPath, String command) {
        if (searchPath == null || searchPath.isBlank())
            return Optional.empty();
        boolean windows = File.separatorChar == '\\';
        var suffixes = windows && !command.contains(".")
                ? List.of(".exe", ".cmd", ".bat", ".com") : List.of("");
        for (String entry : searchPath.split(File.pathSeparator, -1)) {
            try {
                Path directory = Path.of(entry);
                // A relative PATH entry could select an executable from the project being inspected.
                if (!directory.isAbsolute())
                    continue;
                for (String suffix : suffixes) {
                    Path candidate = directory.resolve(command + suffix);
                    if (Files.isRegularFile(candidate)
                            && (windows || Files.isExecutable(candidate)))
                        return Optional.of(candidate);
                }
            } catch (InvalidPathException ignored) {
                // An invalid PATH entry does not invalidate the remaining search locations.
            }
        }
        return Optional.empty();
    }

    private static void drain(Process process, StringBuffer output) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            reader.lines().forEach(line -> output.append(line).append('\n'));
        } catch (java.io.IOException ignored) {
        }
    }

    public record Result(boolean completed, int exitCode, String output) {

        public boolean succeeded() {
            return completed && exitCode == 0;
        }
    }
}
