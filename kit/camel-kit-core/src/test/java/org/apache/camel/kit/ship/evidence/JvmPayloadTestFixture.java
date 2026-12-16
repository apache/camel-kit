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
package org.apache.camel.kit.ship.evidence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipOutputStream;

/** Builds a content-valid, dependency-empty test fixture without consulting a repository. */
public final class JvmPayloadTestFixture {

    private JvmPayloadTestFixture() {
    }

    public static Path create(
            Path directory, JvmPayloadRequest request)
            throws IOException {
        Files.createDirectories(directory);
        List<JvmPayloadArchive.ArtifactFile> artifacts = new ArrayList<>();
        int index = 0;
        for (String root : request.roots()) {
            String[] parts = root.split(":", -1);
            Path jar = directory.resolve("root-" + index++ + ".jar");
            try (ZipOutputStream ignored = new ZipOutputStream(Files.newOutputStream(jar))) {
                // A valid empty JAR is enough: the archive validates coordinates and sizes, never JAR contents.
            }
            artifacts.add(new JvmPayloadArchive.ArtifactFile(
                    parts[0] + ':' + parts[1] + ":jar:" + parts[2], parts[1], parts[2], jar));
        }
        return JvmPayloadArchive.write(
                directory.resolve(JvmPayloadArchive.ARCHIVE_NAME), request, artifacts);
    }
}
