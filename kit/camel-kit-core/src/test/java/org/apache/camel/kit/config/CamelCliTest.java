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
package org.apache.camel.kit.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.camel.kit.util.ProcessRunner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class CamelCliTest {
    @TempDir
    Path root;

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void selectionUsesTheActualInvocationThenHonoursSavedAndExplicitModes() throws Exception {
        Path launcher = root.resolve("custom camel");
        Path jbang = root.resolve("custom jbang");
        script(jbang, "[ \"$1\" = version ] || exit 2\necho 0.1");
        script(launcher,
                "echo 'sun.java.command = org.apache.camel.dsl.jbang.launcher.CamelLauncher --version'\necho 4.22.1");
        check(0, "launcher", launcher, jbang);
        check(0, "jbang", launcher, jbang, "jbang");
        script(launcher, "echo 'sun.java.command = main.CamelJBang --version'\necho 4.22.1");
        check(0, "jbang", launcher, jbang);
        check(1, "unavailable or incompatible", launcher, jbang, "launcher");
        script(launcher, "echo 4.22.1");
        check(1, "Cannot identify", launcher, jbang);
        check(0, "launcher", launcher, jbang, "launcher");
        Files.createDirectory(root.resolve(".camel-kit"));
        Files.writeString(root.resolve(".camel-kit/config.properties"), "camel.cli=launcher\n");
        check(0, "launcher", launcher, jbang);
        check(0, "jbang", launcher, jbang, "jbang");
        Path fakeJava = root.resolve("java");
        script(fakeJava, "echo jdk.compiler@17.0.1");
        check(1, "JDK 21+", launcher, jbang);
        script(fakeJava, "echo java.base@21.0.1");
        check(1, "JDK 21+", launcher, jbang);
        Files.delete(fakeJava);
        Files.delete(launcher);
        check(1, "unavailable or incompatible", launcher, jbang);
        Files.delete(jbang);
        check(1, "JBang unavailable", launcher, jbang, "jbang");
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void standaloneInitAndPreviewWithOnlyJavaAndJBang() throws Exception {
        Path bin = Files.createDirectory(root.resolve("bin"));
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Files.createSymbolicLink(bin.resolve("java"), java);
        script(bin.resolve("jbang"), "[ \"$1\" = version ] || exit 2\necho 0.1");
        for (boolean preview : List.of(true, false)) {
            var args = new java.util.ArrayList<>(
                    List.of(java.toString(), "-cp", System.getProperty("java.class.path"),
                            org.apache.camel.kit.CamelKitMain.class.getName(), "init", "--here", "--ai", "claude",
                            "--no-fetch"));
            if (preview)
                args.add("--dry-run");
            var cmd = new ProcessBuilder(args).directory(root.toFile()).redirectErrorStream(true)
                    .redirectOutput(root.resolve("init.log").toFile());
            cmd.environment().put("PATH", bin.toString());
            cmd.environment().remove("CAMEL_KIT_LAUNCHER");
            cmd.environment().remove("CAMEL_KIT_JBANG");
            var process = cmd.start();
            assertTrue(process.waitFor(60, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), Files.readString(root.resolve("init.log")));
            assertEquals(!preview, Files.exists(root.resolve(".camel-kit/config.properties")));
        }
        assertTrue(Files.readString(root.resolve(".camel-kit/config.properties")).contains("camel.cli=jbang"));
    }

    @Test
    @org.junit.jupiter.api.Tag("cli-compat")
    @EnabledOnOs(OS.WINDOWS)
    void mixedCaseWindowsPathSkipsInvalidEntriesAndFindsCommandShims() throws Exception {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        Files.writeString(root.resolve("kit-probe.cmd"), "@echo off\r\necho shim-found\r\n");
        var cmd = new ProcessBuilder(
                bin.resolve("java.exe").toString(), "-cp", System.getProperty("java.class.path"),
                getClass().getName(), "--probe-shim").redirectErrorStream(true);
        cmd.environment().keySet().removeIf(key -> key.equalsIgnoreCase("PATH"));
        cmd.environment().put("Path", "\"bad\";.;" + root);
        var process = cmd.start();
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue());
    }

    private void script(Path file, String body) throws Exception {
        Files.writeString(file, "#!/bin/sh\n" + body + "\n");
        assertTrue(file.toFile().setExecutable(true));
    }

    private void check(int status, String expected, Path launcher, Path jbang, String... args) throws Exception {
        var command = new java.util.ArrayList<>(
                List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp", System.getProperty("java.class.path"), getClass().getName(), root.toString()));
        command.addAll(List.of(args));
        var builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().put("PATH", root + java.io.File.pathSeparator + builder.environment().get("PATH"));
        builder.environment().put("CAMEL_KIT_LAUNCHER", launcher.toString());
        builder.environment().put("CAMEL_KIT_JBANG", jbang.toString());
        var process = builder.start();
        assertTrue(process.waitFor(20, TimeUnit.SECONDS));
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(status, process.exitValue(), output);
        assertTrue(output.contains(expected), output);
    }

    public static void main(String[] args) throws Exception {
        if ("--probe-shim".equals(args[0])) {
            var result = ProcessRunner.run(java.time.Duration.ofSeconds(5), "kit-probe");
            System.exit(result.succeeded() && "shim-found".equals(result.output()) ? 0 : 1);
        }
        System.out.println(CamelCli.select(Path.of(args[0]), args.length > 1 ? args[1] : null, "camel-kit").mode());
    }
}
