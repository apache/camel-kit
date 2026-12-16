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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.kit.workflow.SkillCatalog;

/**
 * Check single-owner resources before Shade keeps the first copy. Save the selected catalog to
 * target/selected-catalog.zip so VerifyPlugin can compare it with the bytes in the finished JAR.
 */
class CheckPackOrigins {
    public static void main(String[] args) throws Exception {
        Set<String> classes = new HashSet<>();
        for (var binding : SkillCatalog.bundled().manifest().contributions().values()) {
            var provider = binding.provider();
            if (provider != null) {
                classes.add(provider.implementation().replace('.', '/') + ".class");
                classes.add(provider.service().replace('.', '/') + ".class");
            }
        }
        Map<String, Path> owners = new HashMap<>();
        for (String entry : System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator))) {
            Path path = Path.of(entry);
            if (Files.isDirectory(path)) {
                try (var files = Files.walk(path)) {
                    check(path, files.filter(Files::isRegularFile).map(path::relativize)
                            .map(file -> file.toString().replace(File.separatorChar, '/')), classes, owners);
                }
            } else {
                try (var jar = new JarFile(path.toFile())) {
                    var files = jar.stream().filter(file -> !file.isDirectory()).map(JarEntry::getName);
                    check(path, files, classes, owners);
                }
            }
        }
        for (String name : classes) {
            if (!owners.containsKey(name)) {
                throw new IllegalStateException("Missing pack provider class " + name);
            }
        }
        String selected = owners.containsKey(SkillCatalog.DISTRIBUTION)
                ? SkillCatalog.DISTRIBUTION : SkillCatalog.DEFAULT;
        try (var in = SkillCatalog.class.getResourceAsStream("/" + selected)) {
            Files.copy(in, Path.of(args[0]), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void check(Path origin, Stream<String> entries, Set<String> classes, Map<String, Path> owners) {
        entries.filter(name -> name.startsWith("META-INF/camel-kit/") || name.startsWith("skills/")
                || name.startsWith("workflow/") || classes.contains(name)
                || name.equals("META-INF/services/org/apache/camel/camel-jbang-plugin/camel-jbang-plugin-kit"))
                .forEach(name -> {
                    Path previous = owners.putIfAbsent(name, origin);
                    if (previous != null) {
                        throw new IllegalStateException("Duplicate " + name + " in " + previous + " and " + origin);
                    }
                });
    }
}
