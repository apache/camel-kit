import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/** Assemble binary licensing from the same runtime artifacts that the packager consumes. */
class BundleLicenses {
    private static final Pattern NOTICE = Pattern.compile("(?i)(?:META-INF/)?NOTICE(\\.(txt|md))?");
    private static final Pattern LICENSE = Pattern.compile("(?i)(?:META-INF/)?(?:licenses?/[^/]+|licen[cs]e([.-][^/]+)?|copying(\\.[^/]+)?"
            + "|third[-_ ]?party[^/]*|(?:asl|lgpl|gpl)[-0-9.]+(\\.txt)?)");

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path module = Path.of(args[1]);
        Path output = Path.of(args[2]);
        Path license = output.resolve(args[3]);
        Path notice = output.resolve(args[4]);
        Path originals = output.resolve("META-INF/bundled-licenses").resolve(args[5]);
        StringBuilder inventory = new StringBuilder(Files.readString(root.resolve("LICENSE")).stripTrailing())
                .append("\n\n").append(Files.readString(module.resolve("src/main/legal/LICENSE")));
        String projectNotice = Files.readString(root.resolve("NOTICE")).strip();
        Path extraNotice = module.resolve("src/main/legal/NOTICE");
        if (Files.exists(extraNotice)) {
            projectNotice += "\n\n" + Files.readString(extraNotice).strip();
        }
        Map<String, List<String>> notices = new LinkedHashMap<>();
        inventory.append("\nBundled runtime artifacts (paths are relative to the root of this archive):\n");
        var classpath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator)))
                .map(Path::of).filter(Files::isRegularFile).sorted(Comparator.comparing(Path::getFileName)).toList();
        int position = 0;
        for (Path path : classpath) {
            inventory.append("\n").append(path.getFileName()).append("\n");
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
                        Files.createDirectories(destination.getParent());
                        Files.write(destination, bytes);
                        inventory.append("  ").append(output.relativize(destination).toString().replace(File.separatorChar, '/'))
                                .append("\n");
                        if (isNotice) {
                            String text = new String(bytes, StandardCharsets.UTF_8).strip();
                            if (!text.isEmpty() && !text.equals(projectNotice)) {
                                notices.computeIfAbsent(text, ignored -> new ArrayList<>()).add(path.getFileName().toString());
                            }
                        }
                    }
                }
            }
        }
        StringBuilder attribution = new StringBuilder(projectNotice).append("\n");
        notices.forEach((text, jars) -> attribution.append("\n").append(String.join(", ", jars)).append("\n\n")
                .append(text).append("\n"));
        Files.createDirectories(license.getParent());
        Files.writeString(license, inventory);
        Files.writeString(notice, attribution);
    }
}
