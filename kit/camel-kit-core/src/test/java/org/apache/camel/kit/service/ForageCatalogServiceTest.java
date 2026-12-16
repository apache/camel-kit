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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForageCatalogServiceTest {

    private byte[] jarWith(String... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String entry : entries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.write(("{\"from\":\"" + entry + "\"}").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    @Test
    void extractsBothCatalogFilesToVersionedCacheDir(@TempDir Path camelKitDir) throws Exception {
        byte[] jar = jarWith("catalog/forage-catalog.json", "catalog/forage-configuration-catalog.json",
                "META-INF/MANIFEST.MF");
        ForageCatalogService service = new ForageCatalogService();

        Path cacheDir = service.cacheFromJar(new ByteArrayInputStream(jar), camelKitDir, "1.5.0");

        assertEquals(camelKitDir.resolve(".cache/forage/1.5.0"), cacheDir);
        assertTrue(Files.exists(cacheDir.resolve("forage-catalog.json")));
        assertTrue(Files.exists(cacheDir.resolve("forage-configuration-catalog.json")));
    }

    @Test
    void missingCatalogEntryLeavesNoPartialCache(@TempDir Path camelKitDir) throws Exception {
        byte[] jar = jarWith("catalog/forage-catalog.json"); // configuration catalog missing
        ForageCatalogService service = new ForageCatalogService();

        assertThrows(IOException.class,
                () -> service.cacheFromJar(new ByteArrayInputStream(jar), camelKitDir, "1.5.0"));
        assertFalse(Files.exists(camelKitDir.resolve(".cache/forage/1.5.0")));
    }

    @Test
    void existingCacheIsNotRedownloaded(@TempDir Path camelKitDir) throws Exception {
        Path existing = camelKitDir.resolve(".cache/forage/1.5.0");
        Files.createDirectories(existing);
        Files.writeString(existing.resolve("forage-catalog.json"), "{}");
        Files.writeString(existing.resolve("forage-configuration-catalog.json"), "{}");

        assertTrue(new ForageCatalogService().isCached(camelKitDir, "1.5.0"));
    }
}
