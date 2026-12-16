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
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/** Assemble binary licensing from the same runtime artifacts that the packager consumes. */
class BundleLicenses {
    private static final Pattern NOTICE = Pattern.compile("(?i)(?:META-INF/)?NOTICE(\\.(txt|md))?");
    private static final Pattern LICENSE = Pattern.compile("(?i)(?:META-INF/)?(?:licenses?/[^/]+|licen[cs]e([.-][^/]+)?|copying(\\.[^/]+)?"
            + "|[^/]+[-_]licen[cs]e(?:\\.(?:txt|md))?|third[-_ ]?party[^/]*|(?:asl|lgpl|gpl)[-0-9.]+(\\.txt)?)");

    private static final Pattern PRIMARY_LICENSE = Pattern.compile("(?i)(?:META-INF/)?(?:licen[cs]e(?:\\.(?:txt|md))?|copying(?:\\.txt)?)");

    private static final Pattern APACHE_NAME = Pattern.compile("(?i)(?:the )?apache(?: software)?(?: license)?(?:,? version)?[- ]2\\.0");
    private static final Pattern APACHE_URL = Pattern.compile("https?://(?:www\\.apache\\.org/licenses/LICENSE-2\\.0(?:\\.txt)?"
            + "|repository\\.jboss\\.org/licenses/apache-2\\.0\\.txt)");

    private static void readPomReport(Path report, Map<String, Set<String>> declarations,
            Map<String, Set<String>> inactiveOsDependencies) throws IOException {
        for (String line : Files.readAllLines(report)) {
            String[] fields = line.split("\\t", -1);
            if (fields.length != 3
                    || (fields[0].equals("@inactive-os") && (fields[1].isBlank() || fields[2].isBlank()))) {
                throw new IllegalArgumentException("Invalid Maven license declaration in " + report + ": " + line);
            }
            if (fields[0].equals("@inactive-os")) {
                inactiveOsDependencies.computeIfAbsent(fields[1], ignored -> new HashSet<>()).add(fields[2]);
                continue;
            }
            String name = fields[1];
            String url = fields[2];
            String license = APACHE_NAME.matcher(name).matches() && APACHE_URL.matcher(url).matches()
                    ? "Apache-2.0" : name + " <" + url + ">";
            declarations.computeIfAbsent(fields[0], ignored -> new HashSet<>()).add(license);
        }
    }

    private record ReviewedLicense(String version, String section) {
        String heading() {
            return section.replace("{version}", version);
        }

        Set<String> expectedPomLicenses() {
            return Set.of(section.split(" \\| "));
        }

        boolean coversInactiveOsDependency(Set<String> versions, String supplement) {
            if (version.equals("*")) {
                return !versions.isEmpty() && expectedPomLicenses().contains("Apache-2.0");
            }
            return versions.equals(Set.of(version)) && supplement.contains(heading());
        }

        String verify(String id, String[] coordinate, Path jar, String supplement, Path legal,
                Map<String, Set<String>> declarations) {
            String classifier = coordinate.length == 4 ? "-" + coordinate[3] : "";
            if (version.equals("*")) {
                String filename = jar.getFileName().toString();
                String prefix = coordinate[1] + "-";
                String suffix = classifier + ".jar";
                if (!filename.startsWith(prefix) || !filename.endsWith(suffix)) {
                    throw new IllegalArgumentException("Unexpected filename for " + id + ": " + filename);
                }
                String resolved = filename.substring(prefix.length(), filename.length() - suffix.length());
                String gav = coordinate[0] + ":" + coordinate[1] + ":" + resolved;
                Set<String> expected = expectedPomLicenses();
                Set<String> actual = declarations.getOrDefault(gav, Set.of());
                if (!expected.contains("Apache-2.0") || !actual.equals(expected)) {
                    throw new IllegalArgumentException("Review " + legal + " for " + gav + ": expected POM licenses "
                            + expected + ", found " + actual);
                }
                return "Apache-2.0";
            }
            String filename = coordinate[1] + "-" + version + classifier + ".jar";
            String heading = heading();
            if (!jar.getFileName().toString().equals(filename)
                    || !supplement.contains(heading)) {
                throw new IllegalArgumentException("Review " + legal + " for " + id + " (" + jar.getFileName()
                        + "): expected " + filename + " and license section " + heading);
            }
            return heading;
        }
    }

    private static Map<String, ReviewedLicense> readReviewedLicenses(Path legal) throws IOException {
        Map<String, ReviewedLicense> reviewed = new HashMap<>();
        for (String line : Files.readAllLines(legal.resolve("dependencies.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] fields = line.split("\t", -1);
            if (fields.length != 3 || fields[1].isBlank() || fields[2].isBlank()
                    || reviewed.put(fields[0], new ReviewedLicense(fields[1], fields[2])) != null) {
                throw new IllegalArgumentException("Invalid license record in " + legal + ": " + line);
            }
        }
        return reviewed;
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path module = Path.of(args[1]);
        Path output = Path.of(args[2]);
        Path license = output.resolve(args[3]);
        Path notice = output.resolve(args[4]);
        Path originals = output.resolve("META-INF/bundled-licenses").resolve(args[5]);
        Path legal = module.resolve("src/main/legal");
        String supplement = Files.readString(legal.resolve("LICENSE"));
        Map<String, ReviewedLicense> reviewed = readReviewedLicenses(legal);
        Map<String, Set<String>> declarations = new HashMap<>();
        Map<String, Set<String>> inactiveOsDependencies = new HashMap<>();
        readPomReport(Path.of(args[7]), declarations, inactiveOsDependencies);
        Set<String> unused = new TreeSet<>(reviewed.keySet());
        Properties artifacts = new Properties();
        try (var in = Files.newInputStream(Path.of(args[6]))) {
            artifacts.load(in);
        }
        Map<Path, String> coordinates = new HashMap<>();
        artifacts.forEach((key, file) -> coordinates.put(Path.of(file.toString()).toAbsolutePath().normalize(), key.toString()));
        StringBuilder inventory = new StringBuilder(Files.readString(root.resolve("LICENSE")).stripTrailing())
                .append("\n\n").append(supplement);
        String projectNotice = Files.readString(root.resolve("NOTICE")).replace("\r\n", "\n").strip();
        Path extraNotice = module.resolve("src/main/legal/NOTICE");
        Map<String, List<String>> notices = new LinkedHashMap<>();
        inventory.append("\nBundled runtime artifacts (paths are relative to the root of this archive):\n");
        var classpath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator)))
                .map(Path::of).filter(Files::isRegularFile).sorted(Comparator.comparing(Path::getFileName)).toList();
        int position = 0;
        for (Path path : classpath) {
            String coordinate = coordinates.get(path.toAbsolutePath().normalize());
            if (coordinate == null) {
                throw new IllegalArgumentException("No Maven coordinate for " + path);
            }
            String[] parts = coordinate.split(":");
            String id = parts[0] + ":" + parts[1] + (parts.length == 4 ? ":" + parts[3] : "");
            inventory.append("\n").append(path.getFileName()).append("\n");
            ReviewedLicense record = reviewed.get(id);
            if (record != null) {
                unused.remove(id);
                String section = record.verify(id, parts, path, supplement, legal, declarations);
                inventory.append("  Reviewed license: ").append(section).append("\n");
            }
            boolean primaryLicense = false;
            // Maven coordinates from different groups can have identical JAR filenames.
            Path origin = originals.resolve(++position + "-" + path.getFileName());
            try (var jar = new JarFile(path.toFile())) {
                for (var entry : jar.stream().filter(e -> !e.isDirectory()).toList()) {
                    String name = entry.getName();
                    boolean isNotice = NOTICE.matcher(name).matches();
                    if (!isNotice && !LICENSE.matcher(name).matches()) {
                        continue;
                    }
                    Path destination = origin.resolve(name).normalize();
                    if (!destination.startsWith(origin)) {
                        throw new IllegalArgumentException("Invalid license path in " + path + ": " + name);
                    }
                    try (var in = jar.getInputStream(entry)) {
                        byte[] bytes = in.readAllBytes();
                        if (PRIMARY_LICENSE.matcher(name).matches() && !new String(bytes, StandardCharsets.UTF_8).isBlank()) {
                            primaryLicense = true;
                        }
                        Files.createDirectories(destination.getParent());
                        Files.write(destination, bytes);
                        inventory.append("  ").append(output.relativize(destination).toString().replace(File.separatorChar, '/'))
                                .append("\n");
                        if (isNotice) {
                            String text = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
                            if (text.equals(projectNotice) || text.startsWith(projectNotice + "\n")) {
                                text = text.substring(projectNotice.length()).stripLeading();
                            }
                            if (!text.isEmpty()) {
                                notices.computeIfAbsent(text, ignored -> new ArrayList<>()).add(path.getFileName().toString());
                            }
                        }
                    }
                }
            }
            if (!primaryLicense && record == null) {
                throw new IllegalArgumentException(id + " (" + path.getFileName()
                        + ") has no primary license. Review its terms and record them in " + legal);
            }
        }
        unused.removeIf(id -> reviewed.get(id).coversInactiveOsDependency(
                inactiveOsDependencies.getOrDefault(id, Set.of()), supplement));
        if (!unused.isEmpty()) {
            throw new IllegalArgumentException("Unused or stale license records in "
                    + legal.resolve("dependencies.tsv") + ": " + unused);
        }
        StringBuilder attribution = new StringBuilder(projectNotice).append("\n");
        if (Files.exists(extraNotice)) {
            attribution.append("\n").append(Files.readString(extraNotice).strip()).append("\n");
        }
        notices.forEach((text, jars) -> attribution.append("\n").append(String.join(", ", jars)).append("\n\n")
                .append(text).append("\n"));
        Files.createDirectories(license.getParent());
        Files.writeString(license, inventory);
        Files.writeString(notice, attribution);
    }
}
