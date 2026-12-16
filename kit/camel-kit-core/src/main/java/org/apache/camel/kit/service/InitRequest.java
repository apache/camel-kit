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
package org.apache.camel.kit.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.apache.camel.kit.config.CamelCli;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.output.Printer;

/**
 * Request for initializing a Camel-Kit workspace.
 *
 * <p>
 * {@code recordBaseline} is opt-in: when set, init runs the existing project's tests once to record a baseline result.
 * It is off by default because that executes project build and test code.
 */
public record InitRequest(
        String projectName,
        String agentName,
        Path targetDir,
        String citrusVersion,
        boolean noFetch,
        boolean withCitrusMcp,
        String sourcePlatform,
        String commandPrefix,
        String defaultCitrusVersion,
        DistributionConfig distribution,
        Printer printer,
        InitProgress progress,
        InitReporter reporter,
        boolean dryRun,
        boolean replaceWrapper,
        boolean recordBaseline,
        List<String> replace,
        CamelCli cli) {

    public InitRequest(
                       String projectName,
                       String agentName,
                       Path targetDir,
                       String citrusVersion,
                       boolean noFetch,
                       boolean withCitrusMcp,
                       String sourcePlatform,
                       String commandPrefix,
                       String defaultCitrusVersion,
                       DistributionConfig distribution,
                       Printer printer,
                       InitProgress progress,
                       InitReporter reporter,
                       boolean dryRun,
                       boolean replaceWrapper,
                       boolean recordBaseline,
                       List<String> replace) {
        this(projectName, agentName, targetDir, citrusVersion, noFetch, withCitrusMcp, sourcePlatform, commandPrefix,
             defaultCitrusVersion, distribution, printer, progress, reporter, dryRun, replaceWrapper, recordBaseline,
             replace, CamelCli.JBANG);
    }

    /**
     * Creates a request with default flags (no dry-run, no wrapper replacement, no baseline recording). Used by tests
     * that predate the new flags.
     */
    public InitRequest(
                       String projectName,
                       String agentName,
                       Path targetDir,
                       String citrusVersion,
                       boolean noFetch,
                       boolean withCitrusMcp,
                       String sourcePlatform,
                       String commandPrefix,
                       String defaultCitrusVersion,
                       DistributionConfig distribution,
                       Printer printer,
                       InitProgress progress,
                       InitReporter reporter) {
        this(projectName, agentName, targetDir, citrusVersion, noFetch, withCitrusMcp, sourcePlatform,
             commandPrefix, defaultCitrusVersion, distribution, printer, progress, reporter, false, false, false);
    }

    /**
     * Creates a request that does not run the project's tests to record a baseline.
     */
    public InitRequest(
                       String projectName,
                       String agentName,
                       Path targetDir,
                       String citrusVersion,
                       boolean noFetch,
                       boolean withCitrusMcp,
                       String sourcePlatform,
                       String commandPrefix,
                       String defaultCitrusVersion,
                       DistributionConfig distribution,
                       Printer printer,
                       InitProgress progress,
                       InitReporter reporter,
                       boolean dryRun,
                       boolean replaceWrapper) {
        this(projectName, agentName, targetDir, citrusVersion, noFetch, withCitrusMcp, sourcePlatform,
             commandPrefix, defaultCitrusVersion, distribution, printer, progress, reporter, dryRun,
             replaceWrapper, false);
    }

    public InitRequest(
                       String projectName,
                       String agentName,
                       Path targetDir,
                       String citrusVersion,
                       boolean noFetch,
                       boolean withCitrusMcp,
                       String sourcePlatform,
                       String commandPrefix,
                       String defaultCitrusVersion,
                       DistributionConfig distribution,
                       Printer printer,
                       InitProgress progress,
                       InitReporter reporter,
                       boolean dryRun,
                       boolean replaceWrapper,
                       boolean recordBaseline) {
        this(projectName, agentName, targetDir, citrusVersion, noFetch, withCitrusMcp, sourcePlatform,
             commandPrefix, defaultCitrusVersion, distribution, printer, progress, reporter, dryRun,
             replaceWrapper, recordBaseline, List.of());
    }

    public InitRequest(
                       String projectName,
                       String agentName,
                       Path targetDir,
                       String citrusVersion,
                       boolean noFetch,
                       boolean withCitrusMcp,
                       String sourcePlatform,
                       String commandPrefix,
                       String defaultCitrusVersion,
                       DistributionConfig distribution,
                       Printer printer,
                       InitProgress progress,
                       InitReporter reporter,
                       List<String> replace) {
        this(projectName, agentName, targetDir, citrusVersion, noFetch, withCitrusMcp, sourcePlatform,
             commandPrefix, defaultCitrusVersion, distribution, printer, progress, reporter, false, false, false,
             replace);
    }

    public InitRequest {
        Objects.requireNonNull(projectName, "projectName");
        Objects.requireNonNull(agentName, "agentName");
        Objects.requireNonNull(targetDir, "targetDir");
        targetDir = targetDir.toAbsolutePath().normalize();
        Objects.requireNonNull(citrusVersion, "citrusVersion");
        Objects.requireNonNull(commandPrefix, "commandPrefix");
        Objects.requireNonNull(defaultCitrusVersion, "defaultCitrusVersion");
        Objects.requireNonNull(distribution, "distribution");
        Objects.requireNonNull(printer, "printer");
        progress = progress == null ? InitProgress.noop() : progress;
        reporter = reporter == null ? InitReporter.noop() : reporter;
        replace = replace == null ? List.of() : List.copyOf(replace);
    }

    String resolvedCitrusVersion() {
        return "default".equals(citrusVersion) ? defaultCitrusVersion : citrusVersion;
    }
}
