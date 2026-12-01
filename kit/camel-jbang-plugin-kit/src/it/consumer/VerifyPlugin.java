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
            if ((standard || bindings.containsKey("provider/mule"))
                    && catalog.graphTypes().requireAdapter("mule").summarize(graph.graph()).isEmpty()) {
                throw new AssertionError("Packaged Mule adapter did not summarize the orders fixture");
            }
        }
    }
}
