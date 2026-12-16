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
package org.apache.camel.kit.workflow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.camel.kit.doc.FrontmatterHandler;
import org.apache.camel.kit.util.AtomicFileWriter;
import org.apache.camel.kit.workflow.SkillPack.Declaration;
import org.apache.camel.kit.workflow.SkillPack.Entry;
import org.apache.camel.kit.workflow.WorkflowManifest.WorkflowCommand;
import org.apache.camel.kit.workflow.WorkflowManifest.WorkflowSkill;

import com.fasterxml.jackson.databind.JsonNode;

/** Maven entry point. Pack selection and resource lookup happen before packaging, never in the user's workspace. */
public final class SkillPackCompiler {

    private static final Pattern GUIDE_REFERENCE = Pattern.compile("(?<![A-Za-z0-9_.-])((?:(?:"
                                                                   + SkillPack.ID
                                                                   + "/)?guides/|shared/)[A-Za-z0-9_./-]+?\\.md|"
                                                                   + SkillPack.ID
                                                                   + "/SKILL\\.md)(?![A-Za-z0-9_/-]|\\.[A-Za-z0-9])");
    private static final Pattern STEP_MARKER = Pattern.compile(
            "(?m)^<!-- camel-kit:step (" + SkillPack.ID + ") -->(?=\\r?$)((?:\\r?\\n){0,2})");

    private final ClassLoader loader;
    private final Map<Declaration, byte[]> resources = new HashMap<>();
    private final Map<String, Declaration> base = new TreeMap<>();

    private SkillPackCompiler(ClassLoader loader) {
        this.loader = loader;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) {
            throw new IllegalArgumentException("Usage: SkillPackCompiler <output-catalog.zip> [pack-id,...]");
        }
        List<String> packs = args.length == 1 || args[1].isBlank() ? List.of() : Arrays.asList(args[1].split(",", -1));
        Path output = Path.of(args[0]).toAbsolutePath();
        try {
            writeCatalog(output, compile(SkillPackCompiler.class.getClassLoader(), packs));
        } catch (IOException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    static void writeCatalog(Path output, byte[] bytes) throws IOException {
        try {
            Files.createDirectories(output.getParent());
            AtomicFileWriter.write(output, bytes);
        } catch (IOException e) {
            throw new IOException("Cannot write skill catalog " + output + " (" + e + ")", e);
        }
    }

    static byte[] compile(ClassLoader loader, List<String> selected) throws Exception {
        List<String> ids = new ArrayList<>(List.of("core"));
        if (!selected.contains("developer-tasks")) {
            ids.add("developer-tasks");
        }
        ids.addAll(selected);
        Map<String, SkillPack> packs = SkillPack.load(loader, ids);
        return new SkillPackCompiler(loader).assemble(packs);
    }

    private byte[] assemble(Map<String, SkillPack> packs) throws Exception {
        WorkflowManifest workflow = readCore(packs);
        for (SkillPack pack : packs.values()) {
            readDeclarations(pack.id(), pack.add());
            readDeclarations(pack.id(), pack.replace());
        }
        Map<String, Declaration> definitions = SkillPack.definitions(packs, base);
        Map<String, Declaration> entries = SkillPack.resolve(packs, definitions, workflow);
        Map<String, byte[]> files = new TreeMap<>();
        Map<String, SkillCatalog.Binding> bindings = new TreeMap<>();
        Map<String, List<String>> steps = new TreeMap<>();
        Map<String, Integer> protocolPositions = new HashMap<>();
        Map<String, String> stageSkills = new HashMap<>();
        workflow.stages().forEach(stage -> stageSkills.put(stage.id(), stage.skill()));
        for (Declaration d : entries.values()) {
            String path;
            switch (d.kind()) {
                case "skill", "resource" -> {
                    path = d.kind().equals("skill") ? d.name() + "/SKILL.md" : d.name();
                    files.put(path, resources.get(d));
                }
                case "step" -> {
                    String[] parts = d.name().split("/");
                    String skill = stageSkills.get(parts[0]);
                    if (skill == null) {
                        throw d.error("unknown workflow stage " + parts[0]);
                    }
                    path = skill + "/SKILL.md";
                    String point = parts[0] + "/" + parts[1];
                    List<String> instructions = steps.computeIfAbsent(point, unused -> new ArrayList<>());
                    WorkflowHook hook = d.entry().hook();
                    if (hook == null) {
                        instructions.add(new String(resources.get(d), StandardCharsets.UTF_8).strip());
                    } else {
                        instructions.add(hook.instructions(d.key()));
                        protocolPositions.put(point, instructions.size());
                    }
                }
                case "provider" -> path = null;
                default -> throw d.error("unknown contribution kind");
            }
            for (String handle : d.entry().handles()) {
                // An explicit exclusion removes the invocation but leaves its handler available.
                Declaration handled = entries.getOrDefault(handle, definitions.get(handle));
                if (handled == null || handled.entry().hook() == null) {
                    throw d.error("handles references an undeclared hook: " + handle);
                }
            }
            List<String> requires = requirements(d, path, definitions);
            for (String key : requires) {
                SkillPack.requireContribution(d, key, entries, packs);
            }
            Declaration original = definitions.get(d.key());
            String replacesPack = original != null && !original.pack().equals(d.pack()) ? original.pack() : null;
            bindings.put(d.key(),
                    new SkillCatalog.Binding(
                            d.pack(), d.entry().contract(), requires, path, d.entry().provider(), d.entry().hook(),
                            d.entry().handles(), replacesPack));
        }
        WorkflowManifest effective = composeWorkflow(workflow, entries, definitions, steps);
        protocolPositions.forEach((point, position) -> steps.get(point).add(position, WorkflowHook.PROTOCOL));
        bindSteps(stageSkills, files, steps, entries);
        filterMigrationGuideManifest(files, packs.keySet());
        var manifest = new SkillCatalog.Manifest(1, List.copyOf(packs.keySet()), effective, bindings);
        return archive(new SkillCatalog(manifest, files, null));
    }

    /**
     * Graph-analysis guides live in the shared brainstorm skill, so their family cannot be read from the declaring
     * pack. A dispatch row that loads one is kept only when a family that can use it is selected.
     */
    private static final Map<String, Set<String>> GRAPH_GUIDE_FAMILIES = Map.of(
            "camel-brainstorm/guides/migration-mule-graph-analysis.md", Set.of("mule"),
            "camel-brainstorm/guides/migration-biztalk-graph-analysis.md", Set.of("biztalk"),
            "camel-brainstorm/guides/migration-graph-analysis.md", Set.of("camel-upgrade", "fuse"));
    /** Vendor rows of the "Supported Vendors" table, keyed by their bold label. */
    private static final Map<String, String> VENDOR_FAMILIES = Map.of(
            "MuleSoft Mule", "mule",
            "Apache Camel 2.x/3.x", "camel-upgrade",
            "Microsoft BizTalk", "biztalk",
            "JBoss Fuse 6.x/7.x", "fuse");
    private static final List<String> DISPATCH_TABLE_HEADERS = List.of(
            "| Step | Guide | Shared Guide |", "| Node type in stats |", "| Vendor | Key Signals |");

    private void filterMigrationGuideManifest(Map<String, byte[]> files, Set<String> selectedPacks) throws IOException {
        String skillPath = "camel-migrate/SKILL.md";
        byte[] source = files.get(skillPath);
        if (source == null) {
            return;
        }
        String text = new String(source, StandardCharsets.UTF_8);
        String[] lines = text.split("\\R", -1);
        StringBuilder filtered = new StringBuilder(text.length());
        boolean inDispatchTable = false;
        boolean migrationDispatch = false;
        Set<String> emittedPhases = new HashSet<>();
        Set<String> phaseSteps = new HashSet<>();
        List<SkillPack.MigrationPhase> phases = new ArrayList<>();
        try {
            for (SkillPack pack : SkillPack.load(loader, List.copyOf(selectedPacks)).values()) {
                phases.addAll(pack.migrationPhases());
                pack.migrationPhases().forEach(phase -> phaseSteps.add(phase.step()));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load migration phase declarations", e);
        }
        phases.sort(Comparator.comparing(SkillPack.MigrationPhase::step));
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (DISPATCH_TABLE_HEADERS.stream().anyMatch(line::startsWith)) {
                inDispatchTable = true;
                migrationDispatch = line.startsWith(DISPATCH_TABLE_HEADERS.getFirst());
            } else if (inDispatchTable && !line.startsWith("|")) {
                inDispatchTable = false;
                migrationDispatch = false;
            }
            boolean replacedStaticPhase = migrationDispatch && line.startsWith("|")
                    && phaseSteps.contains(tableStep(line));
            String step = migrationDispatch && line.startsWith("|") ? tableStep(line) : "";
            if (step.matches("R[12]")) {
                // Pack-declared phase rows sit before the shared review step of the same phase.
                appendPhaseRows(filtered, phases, step.charAt(1), emittedPhases, files);
            }
            if (!replacedStaticPhase && (!inDispatchTable || !line.startsWith("|")
                    || guideRowAvailable(line, files) && familyRowSelected(line, selectedPacks))) {
                filtered.append(line);
                if (i < lines.length - 1) {
                    filtered.append('\n');
                }
            }
        }
        files.put(skillPath, filtered.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void appendPhaseRows(
            StringBuilder out, List<SkillPack.MigrationPhase> phases, char phaseDigit, Set<String> emitted,
            Map<String, byte[]> files)
            throws IOException {
        for (var phase : phases) {
            if (phase.step().charAt(1) != phaseDigit) {
                continue;
            }
            String shared = phase.sharedGuide() == null || phase.sharedGuide().isBlank() ? "—" : phase.sharedGuide();
            String row = "| " + phase.step() + " | " + phase.guide() + " | " + shared + " | "
                         + (phase.tokens() == null ? "" : phase.tokens()) + " | "
                         + (phase.when() == null ? "" : phase.when()) + " |";
            if (!emitted.add(row)) {
                continue;
            }
            String guidePath = "camel-migrate/" + phase.guide();
            if (!files.containsKey(guidePath)) {
                throw new IOException("Pack phase dispatch references a guide that is not installed: " + row);
            }
            if (phase.sharedGuide() != null && !phase.sharedGuide().isBlank()) {
                String sharedGuidePath = dispatchResourcePath(phase.sharedGuide());
                if (!files.containsKey(sharedGuidePath)) {
                    throw new IOException(
                            "Pack phase dispatch references a shared guide that is not installed: "
                                          + phase.sharedGuide() + " (" + row + ")");
                }
            }
            out.append(row).append('\n');
        }
    }

    private static String dispatchResourcePath(String guide) throws IOException {
        if (!SkillCatalog.safePath(guide)) {
            throw new IOException("Invalid shared migration guide path: " + guide);
        }
        if (guide.startsWith("guides/")) {
            return "camel-migrate/" + guide;
        }
        if (guide.startsWith("shared/")) {
            return guide;
        }
        if (guide.startsWith("camel-migrate/") || guide.startsWith("camel-brainstorm/")) {
            return guide;
        }
        throw new IOException("Invalid shared migration guide path: " + guide);
    }

    private static String tableStep(String line) {
        String[] columns = line.split("\\|", -1);
        return columns.length > 1 ? columns[1].strip() : "";
    }

    private static boolean familyRowSelected(String line, Set<String> selectedPacks) {
        Matcher references = GUIDE_REFERENCE.matcher(line);
        while (references.find()) {
            Set<String> families = GRAPH_GUIDE_FAMILIES.get(references.group(1));
            if (families != null && families.stream().noneMatch(selectedPacks::contains)) {
                return false;
            }
        }
        for (var vendor : VENDOR_FAMILIES.entrySet()) {
            if (line.startsWith("| **" + vendor.getKey() + "**") && !selectedPacks.contains(vendor.getValue())) {
                return false;
            }
        }
        return true;
    }

    private boolean guideRowAvailable(String line, Map<String, byte[]> files) {
        Matcher references = GUIDE_REFERENCE.matcher(line);
        while (references.find()) {
            String reference = references.group(1);
            String path = reference.startsWith("guides/") ? "camel-migrate/" + reference : reference;
            if (!files.containsKey(path)) {
                return false;
            }
        }
        return true;
    }

    private List<String> requirements(Declaration declaration, String path, Map<String, Declaration> definitions) {
        var requires = new TreeSet<>(declaration.entry().requires());
        if (declaration.entry().hook() != null) {
            requires.add(declaration.entry().hook().handler());
        } else if (path != null && path.endsWith(".md")) {
            String owner = path.substring(0, path.indexOf('/'));
            Matcher links = GUIDE_REFERENCE.matcher(new String(resources.get(declaration), StandardCharsets.UTF_8));
            while (links.find()) {
                String link = links.group(1);
                String target = link.startsWith("guides/") ? owner + "/" + link : link;
                String key = target.endsWith("/SKILL.md")
                        ? "skill/" + target.substring(0, target.indexOf('/'))
                        : "resource/" + target;
                // Only declared destinations denote Kit assets. Examples may also name project files.
                if (definitions.containsKey(key) && !key.equals(declaration.key())) {
                    requires.add(key);
                }
            }
        }
        return List.copyOf(requires);
    }

    private WorkflowManifest composeWorkflow(
            WorkflowManifest workflow, Map<String, Declaration> entries,
            Map<String, Declaration> definitions, Map<String, List<String>> steps)
            throws IOException {
        List<WorkflowSkill> skills = new ArrayList<>();
        List<WorkflowCommand> commands = new ArrayList<>(
                workflow.commands().stream()
                        .filter(c -> entries.containsKey("skill/" + c.skill())).toList());
        for (WorkflowSkill skill : workflow.skills()) {
            Declaration d = entries.get("skill/" + skill.name());
            if (d != null) {
                if (skillHeader(d).get("user_invocable").booleanValue() != skill.userInvocable()) {
                    throw d.error("user_invocable differs from the core skill contract");
                }
                skills.add(new WorkflowSkill(
                        skill.name(), skill.userInvocable(), skill.status(), skill.generatedCommand(),
                        d.entry().requires()));
            }
        }
        List<String> routes = new ArrayList<>();
        for (Declaration d : entries.values()) {
            if (!d.kind().equals("skill")
                    || workflow.skills().stream().anyMatch(skill -> skill.name().equals(d.name()))) {
                continue;
            }
            JsonNode header = skillHeader(d);
            boolean visible = header.get("user_invocable").booleanValue();
            Declaration original = definitions.get(d.key());
            if (!d.pack().equals(original.pack())
                    && visible != skillHeader(original).get("user_invocable").booleanValue()) {
                throw d.error("replacement must preserve visibility declared by " + original.location());
            }
            skills.add(new WorkflowSkill(
                    d.name(), visible, visible ? "standalone" : "internal", visible ? d.name() : null,
                    d.entry().requires()));
            if (visible) {
                String description = header.get("description").textValue();
                commands.add(new WorkflowCommand(
                        d.name(), List.of(), d.name(), true, true, "utility", description, true, false, List.of()));
                routes.add("- /" + d.name() + " — " + description);
            }
        }
        if (!routes.isEmpty()) {
            steps.computeIfAbsent("route/choose", unused -> new ArrayList<>()).add(
                    "For a matching request, invoke the corresponding installed skill:\n\n"
                                                                                   + String.join("\n", routes));
        }
        var effective = new WorkflowManifest(
                workflow.version(), workflow.description(), commands, skills,
                workflow.stages(), workflow.artifacts(), workflow.mcpServers(), workflow.websiteReference());
        WorkflowManifestValidator.validateOrThrow(effective);
        return effective;
    }

    private WorkflowManifest readCore(Map<String, SkillPack> packs) throws Exception {
        URL source = SkillPack.uniqueResource(loader, WorkflowManifestLoader.DEFAULT_RESOURCE);
        WorkflowManifest workflow;
        try (var in = source.openStream()) {
            workflow = WorkflowManifestLoader.load(in);
        }
        if (!"1.0".equals(workflow.version())) {
            throw new IOException("Unsupported core workflow contract " + workflow.version() + " in " + source);
        }
        Map<String, WorkflowSkill> classified = new TreeMap<>();
        workflow.skills().forEach(skill -> classified.put(skill.name(), skill));
        Map<Path, List<SkillPack>> modules = new LinkedHashMap<>();
        Map<String, String> guideOwners = guideOwners(packs);
        validateMigrationPhases(packs, guideOwners);
        for (SkillPack pack : packs.values()) {
            URL descriptor = SkillPack.uniqueResource(loader, SkillPack.directory(pack.id()) + "pack.yaml");
            Path module = descriptor.openConnection() instanceof JarURLConnection jar
                    ? Path.of(jar.getJarFileURL().toURI())
                    : Path.of(descriptor.toURI()).getParent().resolve("../../../..").normalize();
            modules.computeIfAbsent(module, unused -> new ArrayList<>()).add(pack);
        }
        for (var module : modules.entrySet()) {
            Path path = module.getKey();
            if (Files.isDirectory(path)) {
                readModuleSkills(path.resolve("skills"), module.getValue(), classified, guideOwners);
            } else {
                try (var fs = FileSystems.newFileSystem(path)) {
                    readModuleSkills(fs.getPath("/skills"), module.getValue(), classified, guideOwners);
                }
            }
        }
        for (var guide : guideOwners.entrySet()) {
            if (!base.containsKey("resource/" + guide.getKey())) {
                throw new IOException(guide.getValue() + ": missing declared migration guide " + guide.getKey());
            }
        }
        for (String name : classified.keySet()) {
            if (!base.containsKey("skill/" + name)) {
                throw new IOException("Core workflow skill missing from the owning pack’s skillTrees: " + name);
            }
        }
        return workflow;
    }

    private Map<String, String> guideOwners(Map<String, SkillPack> packs) throws IOException {
        Map<String, String> owners = new TreeMap<>();
        for (SkillPack pack : packs.values()) {
            for (String guide : pack.guides()) {
                if (!guide.startsWith("guides/") || !SkillCatalog.safePath(guide)) {
                    throw new IOException(pack.id() + ": invalid migration guide path " + guide);
                }
                String path = "camel-migrate/" + guide;
                String previous = owners.putIfAbsent(path, pack.id());
                if (previous != null) {
                    throw new IOException(pack.id() + ": guide " + guide + " is already owned by " + previous);
                }
            }
        }
        return owners;
    }

    private static void validateMigrationPhases(Map<String, SkillPack> packs, Map<String, String> guideOwners)
            throws IOException {
        for (SkillPack pack : packs.values()) {
            for (var phase : pack.migrationPhases()) {
                if (phase.step() == null || !phase.step().matches("[A-Z][12]")
                        || phase.step().matches("R[12]")
                        || phase.guide() == null || !phase.guide().startsWith("guides/")
                        || !SkillCatalog.safePath(phase.guide())
                        || !pack.guides().contains(phase.guide())
                        || !pack.id().equals(guideOwners.get("camel-migrate/" + phase.guide()))) {
                    throw new IOException(pack.id() + ": invalid migration phase declaration " + phase);
                }
                for (String column : List.of(phase.step(), phase.guide(),
                        phase.sharedGuide() == null ? "" : phase.sharedGuide(),
                        phase.tokens() == null ? "" : phase.tokens(), phase.when() == null ? "" : phase.when())) {
                    if (column.contains("|") || column.contains("\n") || column.contains("\r")) {
                        throw new IOException(pack.id() + ": invalid migration phase table value " + phase);
                    }
                }
            }
        }
    }

    private void readModuleSkills(
            Path root, List<SkillPack> packs, Map<String, WorkflowSkill> classified, Map<String, String> guideOwners)
            throws IOException {
        var selected = new HashSet<String>();
        for (SkillPack pack : packs) {
            readSkillTrees(root, pack, classified, guideOwners);
            selected.addAll(pack.skillTrees());
            // A pack may ship its own guides in its own artifact; the shared camel-migrate entry point stays in core.
            if (readDeclaredGuides(root, pack)) {
                selected.add("camel-migrate");
            }
        }
        if (Files.isDirectory(root)) {
            try (var paths = Files.list(root)) {
                for (Path path : paths.filter(Files::isDirectory).sorted().toList()) {
                    String name = path.getFileName().toString();
                    if (!selected.contains(name)) {
                        System.err.println("Skipping skills/" + name + " in " + root.toUri()
                                           + ": no selected pack in this artifact lists it in skillTrees.");
                    }
                }
            }
        }
    }

    /** Reads the guides a pack declares from the artifact that holds the pack, when that artifact contains them. */
    private boolean readDeclaredGuides(Path root, SkillPack pack) throws IOException {
        boolean found = false;
        for (String guide : pack.guides()) {
            String path = "camel-migrate/" + guide;
            Path file = root.resolve(path);
            if (!Files.isRegularFile(file) || base.containsKey("resource/" + path)) {
                continue;
            }
            var d = new Declaration(
                    pack.id(), "resource/" + path, new Entry(1, "skills/" + path, null, List.of(), null, List.of()));
            SkillPack.register(base, d);
            resources.put(d, Files.readAllBytes(file));
            found = true;
        }
        return found;
    }

    private void readSkillTrees(
            Path root, SkillPack pack, Map<String, WorkflowSkill> classified, Map<String, String> guideOwners)
            throws IOException {
        for (String name : pack.skillTrees()) {
            if (!name.matches(SkillPack.ID)) {
                throw new IOException(pack.id() + ": invalid skill tree " + name);
            }
            Path tree = root.resolve(name);
            if (!Files.isDirectory(tree) || !name.equals("shared") && !Files.isRegularFile(tree.resolve("SKILL.md"))) {
                throw new IOException(pack.id() + ": missing skill tree " + name);
            }
            try (var paths = Files.walk(tree)) {
                for (Path file : paths.filter(Files::isRegularFile).sorted().toList()) {
                    String path = root.relativize(file).toString().replace('\\', '/');
                    boolean skill = path.equals(name + "/SKILL.md");
                    String owner = guideOwners.get(path);
                    if (path.startsWith("camel-migrate/guides/") && owner == null) {
                        continue;
                    }
                    if (owner != null && !owner.equals(pack.id())) {
                        continue;
                    }
                    String key = skill ? "skill/" + name : "resource/" + path;
                    if (owner != null && base.containsKey(key)) {
                        continue;
                    }
                    List<String> requires = skill && classified.containsKey(name)
                            ? classified.get(name).requires() : List.of();
                    var d = new Declaration(
                            owner == null ? pack.id() : owner,
                            key, new Entry(1, "skills/" + path, null, requires, null, List.of()));
                    SkillPack.register(base, d);
                    resources.put(d, Files.readAllBytes(file));
                    if (skill && !classified.containsKey(name)) {
                        normalizeSkillHeader(d);
                    }
                }
            }
        }
    }

    private void readDeclarations(String pack, Map<String, Entry> entries) throws IOException {
        for (var item : new TreeMap<>(entries).entrySet()) {
            var d = new Declaration(pack, item.getKey(), item.getValue());
            Entry e = d.entry();
            if (e.contract() != 1) {
                throw d.error("unsupported contribution contract " + e.contract() + " (expected 1)");
            }
            if (e.hook() != null) {
                e.hook().validate(d.key());
                if (e.resource() != null || e.provider() != null) {
                    throw d.error("hook takes the place of step instruction resources");
                }
                continue;
            }
            String id = SkillPack.ID;
            if (d.key().matches("provider/" + id)) {
                if (e.provider() == null || e.resource() != null) {
                    throw d.error("expected a provider with service and implementation");
                }
                validateProvider(d);
                continue;
            }
            boolean file = d.key().startsWith("resource/") && SkillCatalog.safePath(d.key())
                    && d.key().substring("resource/".length()).contains("/") && !d.key().endsWith("/SKILL.md");
            if (!file && !d.key().matches("skill/" + id) && !d.key().matches(WorkflowHook.STEP)) {
                throw d.error("invalid contribution identifier");
            }
            if (d.key().equals("skill/shared")) {
                throw d.error("reserved skill name 'shared' is used for shared resources");
            }
            if (!SkillCatalog.safePath(e.resource()) || e.provider() != null) {
                throw d.error("expected a pack-relative resource");
            }
            String path = SkillPack.directory(pack) + e.resource();
            try {
                URL url = SkillPack.uniqueResource(loader, path);
                if ("file".equals(url.getProtocol()) && !Files.isRegularFile(Path.of(url.toURI()))
                        || url.openConnection() instanceof JarURLConnection jar && jar.getJarEntry().isDirectory()) {
                    throw new IOException("expected a regular file: " + path);
                }
                byte[] bytes;
                try (var in = url.openStream()) {
                    bytes = in.readAllBytes();
                }
                if (d.key().startsWith("step/") && new String(bytes, StandardCharsets.UTF_8).isBlank()) {
                    throw new IOException("empty workflow step instructions");
                }
                resources.put(d, bytes);
            } catch (IOException | java.net.URISyntaxException ex) {
                throw d.error(ex.getMessage());
            }
            if (d.kind().equals("skill")) {
                normalizeSkillHeader(d);
            }
        }
    }

    private void normalizeSkillHeader(Declaration d) throws IOException {
        JsonNode header = skillHeader(d);
        String text = new String(resources.get(d), StandardCharsets.UTF_8);
        String yaml = FrontmatterHandler.extractFrontmatterYaml(text);
        // Host metadata adapters insert their visibility flags next to a top-level block key.
        if (!Pattern.compile("(?m)^user_invocable: *(true|false) *(#.*)?$").matcher(yaml).find()) {
            String normalized = SkillPack.YAML.writeValueAsString(header) + "---\n"
                                + FrontmatterHandler.extractBody(text);
            resources.put(d, normalized.getBytes(StandardCharsets.UTF_8));
        }
    }

    private JsonNode skillHeader(Declaration d) throws IOException {
        String yaml = FrontmatterHandler.extractFrontmatterYaml(new String(resources.get(d), StandardCharsets.UTF_8));
        JsonNode header;
        try {
            header = yaml == null ? null : SkillPack.YAML.readTree(yaml);
        } catch (IOException e) {
            throw d.error(e.getMessage());
        }
        if (header == null || !d.name().equals(header.path("name").asText())
                || !header.path("user_invocable").isBoolean()
                || !header.path("description").isTextual() || header.get("description").textValue().isBlank()) {
            throw d.error("SKILL.md requires matching name, description and boolean user_invocable");
        }
        if (header.has("user-invocable") || header.has("disable-model-invocation")
                || header.path("metadata").has("user-invocable")) {
            throw d.error("declare user_invocable only; Kit generates host-specific visibility");
        }
        return header;
    }

    private void validateProvider(Declaration d) throws IOException {
        var provider = d.entry().provider();
        try {
            if (provider.service() == null || provider.implementation() == null) {
                throw d.error("provider requires service and implementation");
            }
            try {
                SkillPack.uniqueResource(loader, provider.service().replace('.', '/') + ".class");
                SkillPack.uniqueResource(loader, provider.implementation().replace('.', '/') + ".class");
            } catch (IOException e) {
                throw d.error("invalid provider " + provider.implementation() + ": " + e.getMessage());
            }
            Class<?> service = Class.forName(provider.service(), false, loader);
            Class<?> impl = Class.forName(provider.implementation(), false, loader);
            if (!service.isInterface() || !Modifier.isPublic(service.getModifiers()) || !service.isAssignableFrom(impl)
                    || !Modifier.isPublic(impl.getModifiers()) || Modifier.isAbstract(impl.getModifiers())) {
                throw d.error("expected a public concrete implementation of " + provider.service() + ": "
                              + provider.implementation());
            }
            impl.getConstructor();
        } catch (ReflectiveOperationException | LinkageError e) {
            throw d.error("invalid provider " + provider + ": " + e);
        }
    }

    private static void bindSteps(
            Map<String, String> stageSkills, Map<String, byte[]> files, Map<String, List<String>> steps,
            Map<String, Declaration> entries)
            throws IOException {
        var bound = new HashSet<String>();
        for (var stage : stageSkills.entrySet()) {
            String path = stage.getValue() + "/SKILL.md";
            Matcher marker = STEP_MARKER.matcher(new String(files.get(path), StandardCharsets.UTF_8));
            StringBuilder content = new StringBuilder();
            while (marker.find()) {
                String point = stage.getKey() + "/" + marker.group(1);
                List<String> instructions = steps.get(point);
                if (instructions != null && !bound.add(point)) {
                    throw stepError(point, path, entries);
                }
                String replacement = instructions == null ? "" : String.join("\n\n", instructions) + marker.group(2);
                marker.appendReplacement(content, Matcher.quoteReplacement(replacement));
            }
            files.put(path, marker.appendTail(content).toString().getBytes(StandardCharsets.UTF_8));
        }
        for (String point : steps.keySet()) {
            if (!bound.contains(point)) {
                throw stepError(point, stageSkills.get(point.split("/")[0]) + "/SKILL.md", entries);
            }
        }
    }

    private static IOException stepError(String point, String path, Map<String, Declaration> entries) {
        var declarations = entries.values().stream().filter(d -> d.key().startsWith("step/" + point + "/"))
                .map(Declaration::location).toList();
        Declaration skill = entries.get("skill/" + path.substring(0, path.indexOf('/')));
        return skill.error("expected one <!-- camel-kit:step " + point.substring(point.indexOf('/') + 1)
                           + " --> marker for " + point + " in " + path
                           + (declarations.isEmpty() ? "" : " required by " + String.join(", ", declarations)));
    }

    private static byte[] archive(SkillCatalog catalog) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(buffer)) {
            writeEntry(zip, SkillCatalog.MANIFEST, SkillCatalog.JSON.writeValueAsBytes(catalog.manifest()));
            for (String path : catalog.paths()) {
                writeEntry(zip, "skills/" + path, catalog.open(path).readAllBytes());
            }
        }
        return buffer.toByteArray();
    }

    private static void writeEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        var entry = new ZipEntry(name);
        entry.setTimeLocal(LocalDateTime.of(1980, 1, 2, 0, 0));
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }
}
