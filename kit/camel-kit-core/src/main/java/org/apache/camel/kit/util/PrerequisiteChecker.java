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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.kit.config.CamelCli;
import org.apache.camel.kit.output.Printer;

/**
 * Checks whether prerequisite tools (Java, JBang, Camel JBang, Camel test plugin) are available on the system. The
 * check is non-blocking: it prints warnings but never fails the init.
 */
public final class PrerequisiteChecker {

    private static final Duration PREREQUISITE_TIMEOUT = Duration.ofSeconds(5);

    private PrerequisiteChecker() {
        // Utility class
    }

    /**
     * Run all prerequisite checks and print a formatted summary.
     */
    public static void check(Printer printer) {
        check(printer, CamelCli.JBANG);
    }

    public static void check(Printer printer, CamelCli cli) {
        List<CheckResult> results = new ArrayList<>();

        results.add(checkJava(cli.launcher() ? 21 : 17));
        if (cli.launcher()) {
            results.add(runSimpleCheck("Camel Launcher", new String[]{cli.executable(), "--version"}, false));
            results.add(new CheckResult(
                    "Java source launcher", CamelCli.sourceLauncherAvailable(), "jdk.compiler",
                    "Use Java 21+ with the jdk.compiler module on PATH"));
        } else {
            results.add(runSimpleCheck("JBang", new String[]{cli.executable(), "version"}, false));
            results.add(checkCamelJBang());
            results.add(checkCamelTestPlugin());
        }

        printer.println(AnsiColors.bold("Prerequisites:"));
        for (CheckResult r : results) {
            String icon = r.found ? AnsiColors.green("✓") : AnsiColors.red("✗");
            String detail;
            if (r.found) {
                detail = AnsiColors.dim("(" + r.version + ")");
            } else {
                String msg = "not found";
                if (r.hint != null) {
                    msg += " — " + AnsiColors.yellow(r.hint);
                }
                detail = AnsiColors.red("(" + msg + ")");
            }
            printer.println(String.format(Locale.ROOT, "  %-19s %s %s", r.name, icon, detail));
        }
        printer.println();
    }

    // ------------------------------------------------------------------
    // Individual checks
    // ------------------------------------------------------------------

    private static CheckResult checkJava(int minimum) {
        String label = "Java " + minimum + "+";
        ProcessRunner.Result result = ProcessRunner.run(PREREQUISITE_TIMEOUT, "java", "-version");
        if (!result.completed()) {
            return new CheckResult(label, false, null, null);
        }

        String version = parseJavaVersion(result.output());
        if (version != null) {
            int major = parseMajorVersion(version);
            if (major >= minimum) {
                return new CheckResult(label, true, version, null);
            }
            return new CheckResult(label, false, null, "found " + version + ", need " + minimum + "+");
        }
        return new CheckResult(label, false, null, null);
    }

    private static CheckResult checkCamelJBang() {
        return runSimpleCheck("Camel JBang", new String[]{"camel", "--version"}, false);
    }

    private static CheckResult checkCamelTestPlugin() {
        CheckResult result = runSimpleCheck("Camel test plugin", new String[]{"camel", "test", "--help"}, true);
        if (!result.found) {
            return new CheckResult(result.name, false, null, missingCamelTestPluginHint());
        }
        return result;
    }

    static String missingCamelTestPluginHint() {
        return "use the pinned Citrus JBang runner for test verification";
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static CheckResult runSimpleCheck(String name, String[] command, boolean ignoreOutput) {
        ProcessRunner.Result result = ProcessRunner.run(PREREQUISITE_TIMEOUT, command);
        if (!result.completed()) {
            return new CheckResult(name, false, null, null);
        }

        if (result.succeeded()) {
            String version = ignoreOutput ? "installed" : extractFirstLine(result.output());
            return new CheckResult(name, true, version, null);
        }
        return new CheckResult(name, false, null, null);
    }

    /**
     * Parse the Java version from {@code java -version} output. Handles both the old format
     * ({@code java version "1.8.0_xxx"}) and the modern format ({@code openjdk version "17.0.1"}).
     */
    public static String parseJavaVersion(String output) {
        Pattern pattern = Pattern.compile("version\\s+\"([^\"]+)\"");
        Matcher matcher = pattern.matcher(output);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    /**
     * Extract the major version number. Handles {@code 1.8.0_xxx} (returns 8) and {@code 17.0.1} (returns 17).
     */
    public static int parseMajorVersion(String version) {
        if (version.startsWith("1.")) {
            // Old-style: 1.8.0_xxx → 8
            String[] parts = version.split("\\.");
            if (parts.length >= 2) {
                try {
                    return Integer.parseInt(parts[1]);
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        // Modern: 17.0.1 → 17
        String[] parts = version.split("[.+\\-]");
        try {
            return Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String extractFirstLine(String output) {
        if (output == null || output.isEmpty()) {
            return "installed";
        }
        String firstLine = output.lines().findFirst().orElse("").trim();
        return firstLine.isEmpty() ? "installed" : firstLine;
    }

    // ------------------------------------------------------------------
    // Result record
    // ------------------------------------------------------------------

    private static final class CheckResult {
        final String name;
        final boolean found;
        final String version;
        final String hint;

        CheckResult(String name, boolean found, String version, String hint) {
            this.name = name;
            this.found = found;
            this.version = version;
            this.hint = hint;
        }
    }
}
