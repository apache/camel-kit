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

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.ship.context.ShipContext;
import org.apache.camel.kit.ship.controller.ShipCoordinator;
import org.apache.camel.kit.ship.controller.ShipRun;
import org.apache.camel.kit.util.ProcessRunner;

/**
 * Resolves the local Pi runtime and builds the coordinator-backed workflow.
 *
 * <p>
 * Executable paths come from explicit options or PATH discovery; the maintained Pi/Node support pins always come from
 * the bundled distribution inside {@link ShipCoordinator}, so no option here can promote an unmaintained version beyond
 * an experimental run. User configuration is loaded only when a start or resume operation launches the workflow and
 * drives the Camel and Citrus artifact policy.
 * </p>
 */
final class ShipRuntime implements ShipCommand.WorkflowLauncher {

    // Mirrored by the --stage-timeout help text in ShipCommand; ShipCommandTest pins the two together.
    static final Duration DEFAULT_STAGE_TIMEOUT = Duration.ofMinutes(10);
    static final String CATALOG_REPOSITORY = "catalog-repository";

    private final Path stateRoot;
    private final String searchPath;

    ShipRuntime(Path stateRoot) {
        this(stateRoot, System.getenv("PATH"));
    }

    ShipRuntime(Path stateRoot, String searchPath) {
        this.stateRoot = Objects.requireNonNull(stateRoot, "state root")
                .toAbsolutePath()
                .normalize();
        this.searchPath = searchPath;
    }

    @Override
    public ShipCommand.Workflow launch(ShipCommand.RuntimeSettings settings) {
        requireLinux();
        ShipCommand.RuntimeSettings resolved = resolve(settings);
        DistributionConfig distribution = DistributionConfig.loadWithOverridesStrict(
                resolved.configFile(), resolved.configProperties());
        ShipCoordinator coordinator = resolved.executionMode().isNative()
                ? ShipCoordinator.nativeHost(stateRoot, resolved.mavenRepository(), distribution,
                        resolved.stageTimeout(), resolved.executionMode())
                : new ShipCoordinator(
                        stateRoot,
                        resolved.piExecutable(),
                        resolved.nodeExecutable(),
                        resolved.mavenRepository(),
                        distribution,
                        resolved.stageTimeout(),
                        resolved.acceptExperimental());
        return new ShipCommand.Workflow() {

            @Override
            public ShipRun submit(String runId, Path resultFile) throws IOException, InterruptedException {
                return coordinator.submit(runId, resultFile);
            }

            @Override
            public ShipRun run(String runId) throws IOException, InterruptedException {
                return coordinator.run(runId);
            }

            @Override
            public ShipRun resume(
                    String runId, List<? extends ShipContext.Input> additions)
                    throws IOException, InterruptedException {
                return coordinator.resume(runId, additions);
            }
        };
    }

    /** Returns the settings with discovery applied and every default filled in. */
    ShipCommand.RuntimeSettings resolve(ShipCommand.RuntimeSettings settings) {
        boolean nativeMode = settings.executionMode().isNative();
        if (nativeMode && (settings.piExecutable() != null || settings.nodeExecutable() != null
                || settings.acceptExperimental())) {
            throw new IllegalArgumentException("Pi/Node options cannot configure a native backend");
        }
        return new ShipCommand.RuntimeSettings(
                nativeMode ? null : resolveExecutable(settings.piExecutable(), "pi", "Pi"),
                nativeMode ? null : resolveExecutable(settings.nodeExecutable(), "node", "Node"),
                settings.mavenRepository() == null
                        ? stateRoot.resolve(CATALOG_REPOSITORY)
                        : settings.mavenRepository(),
                settings.stageTimeout() == null ? DEFAULT_STAGE_TIMEOUT : settings.stageTimeout(),
                settings.acceptExperimental(),
                settings.configFile(),
                settings.configProperties(), settings.executionMode());
    }

    private Path resolveExecutable(Path configured, String name, String label) {
        if (configured != null) {
            return configured;
        }
        return ProcessRunner.findOnPath(searchPath, name).orElseThrow(() -> new IllegalArgumentException(
                label + " is missing or not executable; install " + label
                                                                                                         + " and configure its executable path"));
    }

    // Native dispatch does not broaden the controller's validation and lifecycle platform support.
    private static void requireLinux() {
        String os = System.getProperty("os.name", "");
        if (!os.toLowerCase(Locale.ROOT).contains("linux")) {
            throw new IllegalStateException("Ship currently supports Linux only");
        }
    }
}
