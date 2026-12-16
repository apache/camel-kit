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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ProcessRunnerTest {

    @Test
    void capturesSuccessfulCommandOutput() {
        ProcessRunner.Result result = ProcessRunner.run(
                Duration.ofSeconds(5),
                javaExecutable().toString(),
                "-version");

        assertTrue(result.succeeded());
        assertTrue(result.output().contains("version"));
    }

    @Test
    @Tag("cli-compat")
    void timedOutProbeReleasesItsChildAndWorkingDirectory(@TempDir Path root) throws Exception {
        Path pid = root.resolve("child.pid");
        var result = ProcessRunner.run(root, Duration.ofSeconds(5), javaExecutable().toString(), "-cp",
                System.getProperty("java.class.path"), getClass().getName(), pid.toString());
        assertFalse(result.completed());
        var child = ProcessHandle.of(Long.parseLong(Files.readString(pid)));
        try {
            assertFalse(child.map(ProcessHandle::isAlive).orElse(false), "timed-out probe left its child running");
            assertFalse(Files.exists(root.resolve("continued")), "timed-out wrapper continued after its child exited");
        } finally {
            child.ifPresent(ProcessHandle::destroyForcibly);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            Thread.sleep(30_000);
            return;
        }
        var child = new ProcessBuilder(
                javaExecutable().toString(), "-cp", System.getProperty("java.class.path"),
                ProcessRunnerTest.class.getName()).inheritIO().start();
        Files.writeString(Path.of(args[0]), Long.toString(child.pid()));
        child.waitFor();
        Files.createFile(Path.of(args[0]).resolveSibling("continued"));
    }

    private static Path javaExecutable() {
        String binary = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe"
                : "java";
        return Path.of(System.getProperty("java.home"), "bin", binary);
    }
}
