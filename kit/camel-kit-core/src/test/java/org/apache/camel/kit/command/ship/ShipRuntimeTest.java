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
package org.apache.camel.kit.command.ship;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.apache.camel.kit.util.ProcessRunner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShipRuntimeTest {

    @TempDir
    Path tempDir;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(org.apache.camel.kit.ship.controller.ShipRun.ExecutionMode.class)
    void unsupportedPlatformDiagnosticAppliesToEveryBackend(
            org.apache.camel.kit.ship.controller.ShipRun.ExecutionMode mode) {
        String original = System.getProperty("os.name");
        try {
            System.setProperty("os.name", "Windows 11");
            var runtime = new ShipRuntime(tempDir.resolve("state"), "");
            var settings = new ShipCommand.RuntimeSettings(null, null, null, null, false, null, List.of(), mode);
            var failure = assertThrows(IllegalStateException.class, () -> runtime.launch(settings));
            assertEquals("Ship currently supports Linux only", failure.getMessage());
        } finally {
            if (original == null) {
                System.clearProperty("os.name");
            } else {
                System.setProperty("os.name", original);
            }
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = org.apache.camel.kit.ship.controller.ShipRun.ExecutionMode.class,
                                                  names = {"BOB2_NATIVE", "COPILOT_NATIVE", "CLAUDE_NATIVE"})
    void nativeRuntimeDoesNotDiscoverPiOrNodeAndRejectsTheirOptions(
            org.apache.camel.kit.ship.controller.ShipRun.ExecutionMode mode) {
        ShipRuntime runtime = new ShipRuntime(tempDir.resolve("state"), "");
        var resolved = runtime.resolve(new ShipCommand.RuntimeSettings(
                null, null, null, null, false, null, List.of(), mode));
        assertEquals(mode, resolved.executionMode());
        assertEquals(null, resolved.piExecutable());
        assertEquals(null, resolved.nodeExecutable());
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(new ShipCommand.RuntimeSettings(
                tempDir.resolve("pi"), null, null, null, false, null, List.of(), mode)));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void findsTheFirstExecutableRegularFileOnThePath() throws Exception {
        Path first = Files.createDirectory(tempDir.resolve("first"));
        Path second = Files.createDirectory(tempDir.resolve("second"));
        Files.createDirectory(first.resolve("pi"));
        writeExecutable(second.resolve("pi"));
        String searchPath = String.join(File.pathSeparator,
                first.toString(), "", second.toString());

        Optional<Path> found = ProcessRunner.findOnPath(searchPath, "pi");

        assertEquals(Optional.of(second.resolve("pi")), found);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void skipsNonExecutableCandidates() throws Exception {
        Path directory = Files.createDirectory(tempDir.resolve("bin"));
        Files.writeString(directory.resolve("pi"), "#!/bin/sh\n");
        Files.setPosixFilePermissions(
                directory.resolve("pi"), PosixFilePermissions.fromString("rw-------"));

        assertEquals(Optional.empty(), ProcessRunner.findOnPath(directory.toString(), "pi"));
    }

    @Test
    void returnsEmptyForMissingOrBlankSearchPaths() {
        assertEquals(Optional.empty(), ProcessRunner.findOnPath(null, "pi"));
        assertEquals(Optional.empty(), ProcessRunner.findOnPath("  ", "pi"));
        assertEquals(Optional.empty(),
                ProcessRunner.findOnPath(tempDir.resolve("absent").toString(), "pi"));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void ignoresRelativeSearchPathEntries() throws Exception {
        Path relative = Files.createDirectory(tempDir.resolve("rel-bin"));
        writeExecutable(relative.resolve("pi"));
        String relativeEntry = Path.of("").toAbsolutePath().relativize(relative).toString();

        assertEquals(Optional.empty(), ProcessRunner.findOnPath(relativeEntry, "pi"),
                "relative PATH entries must never resolve against the working directory");
        assertEquals(Optional.of(relative.resolve("pi")),
                ProcessRunner.findOnPath(relative.toString(), "pi"),
                "the same directory is discoverable through its absolute entry");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void resolvesExplicitOptionsOverDiscoveryAndAppliesDefaults() throws Exception {
        Path binDirectory = Files.createDirectory(tempDir.resolve("bin"));
        writeExecutable(binDirectory.resolve("pi"));
        writeExecutable(binDirectory.resolve("node"));
        Path state = tempDir.resolve("state");
        Path explicitPi = tempDir.resolve("explicit-pi");
        ShipRuntime runtime = new ShipRuntime(state, binDirectory.toString());

        ShipCommand.RuntimeSettings defaults = runtime.resolve(new ShipCommand.RuntimeSettings(
                null, null, null, null, false, null, List.of()));
        assertEquals(binDirectory.resolve("pi"), defaults.piExecutable());
        assertEquals(binDirectory.resolve("node"), defaults.nodeExecutable());
        assertEquals(state.toAbsolutePath().normalize().resolve(ShipRuntime.CATALOG_REPOSITORY),
                defaults.mavenRepository());
        assertEquals(ShipRuntime.DEFAULT_STAGE_TIMEOUT, defaults.stageTimeout());
        assertFalse(defaults.acceptExperimental());

        ShipCommand.RuntimeSettings explicit = runtime.resolve(new ShipCommand.RuntimeSettings(
                explicitPi, explicitPi, tempDir.resolve("repo"), Duration.ofSeconds(90), true,
                tempDir.resolve("config"), List.of("camel.main.version=9.9.9")));
        assertEquals(explicitPi, explicit.piExecutable());
        assertEquals(explicitPi, explicit.nodeExecutable());
        assertEquals(tempDir.resolve("repo"), explicit.mavenRepository());
        assertEquals(Duration.ofSeconds(90), explicit.stageTimeout());
        assertTrue(explicit.acceptExperimental());
        assertEquals(tempDir.resolve("config"), explicit.configFile());
        assertEquals(List.of("camel.main.version=9.9.9"), explicit.configProperties());
    }

    @Test
    void missingPiOnThePathReportsCanonicalInstallationGuidance() {
        ShipRuntime runtime = new ShipRuntime(tempDir.resolve("state"), "");

        IllegalArgumentException missing = assertThrows(
                IllegalArgumentException.class,
                () -> runtime.resolve(new ShipCommand.RuntimeSettings(
                        null, null, null, null, false, null, List.of())));

        assertEquals(
                "Pi is missing or not executable; install Pi and configure its executable path",
                missing.getMessage());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void missingNodeOnThePathReportsCanonicalInstallationGuidance() throws Exception {
        Path binDirectory = Files.createDirectory(tempDir.resolve("bin"));
        writeExecutable(binDirectory.resolve("pi"));
        ShipRuntime runtime = new ShipRuntime(tempDir.resolve("state"), binDirectory.toString());

        IllegalArgumentException missing = assertThrows(
                IllegalArgumentException.class,
                () -> runtime.resolve(new ShipCommand.RuntimeSettings(
                        null, null, null, null, false, null, List.of())));

        assertEquals(
                "Node is missing or not executable; install Node and configure its executable path",
                missing.getMessage());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void launchFailsFastOnAMissingConfiguredExecutable() {
        ShipRuntime runtime = new ShipRuntime(tempDir.resolve("state"), "");
        Path absent = tempDir.resolve("absent-pi");

        IllegalArgumentException missing = assertThrows(
                IllegalArgumentException.class,
                () -> runtime.launch(new ShipCommand.RuntimeSettings(
                        absent, absent, null, null, false, null, List.of())));

        assertTrue(missing.getMessage().contains("install Pi"), missing.getMessage());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void launchBuildsACoordinatorBackedWorkflowFromFakeExecutables() throws Exception {
        Path binDirectory = Files.createDirectory(tempDir.resolve("bin"));
        writeExecutable(binDirectory.resolve("pi"));
        writeExecutable(binDirectory.resolve("node"));
        Path configFile = Files.createFile(tempDir.resolve("config.properties"));
        ShipRuntime runtime = new ShipRuntime(
                tempDir.resolve("state"), binDirectory.toString());

        ShipCommand.Workflow workflow = runtime.launch(new ShipCommand.RuntimeSettings(
                null, null, null, Duration.ofSeconds(5), false, configFile, List.of()));

        assertNotNull(workflow);
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void loadsUserConfigurationOnlyWhenLaunchingTheWorkflow() throws Exception {
        Path binDirectory = Files.createDirectory(tempDir.resolve("config-bin"));
        writeExecutable(binDirectory.resolve("pi"));
        writeExecutable(binDirectory.resolve("node"));
        Path configFile = tempDir.resolve("missing-ship.properties");
        ShipRuntime runtime = new ShipRuntime(
                tempDir.resolve("config-state"), binDirectory.toString());
        ShipCommand.RuntimeSettings settings = new ShipCommand.RuntimeSettings(
                null, null, null, Duration.ofSeconds(5), false, configFile, List.of());

        assertNotNull(runtime.resolve(settings), "resolving options must not load user config");

        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class, () -> runtime.launch(settings));
        assertTrue(failure.getMessage().contains(configFile.toString()), failure.getMessage());
    }

    private static void writeExecutable(Path path) throws IOException {
        Files.writeString(path, "#!/bin/sh\nexit 0\n");
        Files.setPosixFilePermissions(
                path, PosixFilePermissions.fromString("rwx------"));
    }
}
