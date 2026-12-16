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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.ServiceLoader;

import org.apache.camel.kit.workflow.MigrationParsers;
import org.apache.camel.kit.workflow.SkillCatalog;

import com.fasterxml.jackson.core.JsonFactory;

/** Run with only the published plugin on the class path. A reactor dependency would mask missing entries. */
class VerifyPlugin {
    public static void main(String[] args) throws Exception {
        ClassLoader plugin = SkillCatalog.class.getClassLoader();
        Thread.currentThread().setContextClassLoader(ClassLoader.getPlatformClassLoader());

        for (String hostClass : List.of("org/aesh/command/Command.class", "org/jline/terminal/Terminal.class",
                "org/apache/camel/dsl/jbang/core/commands/CamelJBangMain.class")) {
            if (plugin.getResource(hostClass) != null) {
                throw new AssertionError("Unexpected host class in the plugin: " + hostClass);
            }
        }
        Properties entry = new Properties();
        String descriptor = "META-INF/services/org/apache/camel/camel-jbang-plugin/camel-jbang-plugin-kit";
        try (var in = plugin.getResourceAsStream(descriptor)) {
            if (in == null) {
                throw new AssertionError("Missing Camel CLI plugin descriptor: " + descriptor);
            }
            entry.load(in);
        }
        String implementation = entry.getProperty("class");
        if (implementation == null || plugin.getResource(implementation.replace('.', '/') + ".class") == null) {
            throw new AssertionError("Missing Camel CLI plugin entry class: " + implementation);
        }

        var factories = ServiceLoader.load(JsonFactory.class, plugin).stream().map(p -> p.type().getName()).toList();
        if (!factories.containsAll(List.of("com.fasterxml.jackson.core.JsonFactory",
                "com.fasterxml.jackson.dataformat.yaml.YAMLFactory"))) {
            throw new AssertionError("Incomplete JSON/YAML service registration: " + factories);
        }

        var catalog = SkillCatalog.bundled();
        if (args.length == 2) {
            var selected = plugin.getResource(SkillCatalog.DISTRIBUTION);
            if (selected == null) {
                selected = plugin.getResource(SkillCatalog.DEFAULT);
            }
            try (var in = selected.openStream()) {
                if (!Arrays.equals(in.readAllBytes(), Files.readAllBytes(Path.of(args[1])))) {
                    throw new AssertionError("The packaged skill catalog differs from the selected input catalog");
                }
            }
        }
        for (String pack : catalog.manifest().packs()) {
            if (plugin.getResource("META-INF/camel-kit/packs/" + pack + "/pack.yaml") == null) {
                throw new AssertionError("Missing descriptor for " + pack);
            }
        }
        for (var binding : catalog.manifest().contributions().values()) {
            var provider = binding.provider();
            if (provider != null) {
                plugin.loadClass(provider.implementation()).asSubclass(plugin.loadClass(provider.service()));
            }
        }
        var bindings = catalog.manifest().contributions();
        boolean standard;
        try (var selection = plugin.getResourceAsStream("META-INF/camel-kit/selected-packs.txt")) {
            standard = plugin.getResource(SkillCatalog.DISTRIBUTION) == null
                    && (selection == null || new String(selection.readAllBytes(), StandardCharsets.UTF_8).isBlank());
        }
        if (standard || bindings.containsKey("provider/mule-xml")) {
            var graph = MigrationParsers.newGraphBuilder("mule-xml").buildWithDiagnostics(Path.of(args[0]));
            if (!graph.successful() || !graph.graph().hasNode("mule-flow:order-ingestion-flow")) {
                throw new AssertionError("Packaged Mule parser did not recognize the orders fixture");
            }
            // An explicit migration goes through the pack registry. The context class loader set above is the
            // host's, as it is when the Camel CLI runs an installed plugin, so a registry that looked the
            // providers up there would report no packs and the command would refuse a platform it actually ships.
            var registered = org.apache.camel.kit.packs.MigrationPackRegistry.getAllPacks().stream()
                    .map(org.apache.camel.kit.packs.MigrationPack::packId).sorted().toList();
            if (!registered.contains("mule")) {
                throw new AssertionError("Packaged migration packs are not visible to the registry: " + registered);
            }
            var scoped = MigrationParsers.newGraphBuilder(catalog, null, "mule")
                    .buildWithDiagnostics(Path.of(args[0]));
            if (!scoped.successful() || !scoped.graph().hasNode("mule-flow:order-ingestion-flow")) {
                throw new AssertionError("Explicit Mule migration produced no graph: " + scoped.failureSummary());
            }
            if ((standard || bindings.containsKey("provider/mule"))
                    && catalog.graphTypes().requireAdapter("mule").summarize(graph.graph()).isEmpty()) {
                throw new AssertionError("Packaged Mule adapter did not summarize the orders fixture");
            }
            if (standard || bindings.containsKey("provider/mule-dataweave")) {
                var dataWeave = MigrationParsers.newGraphBuilder("mule-dataweave")
                        .buildWithDiagnostics(Path.of(args[0]));
                if (!dataWeave.successful() || !dataWeave.graph().hasNode("dataweave:transform-order.dwl")) {
                    throw new AssertionError("Packaged Mule DataWeave parser did not recognize the standalone script");
                }
            }
        }
    }
}
