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
package org.apache.camel.kit;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

@Tag("cli-compat")
class ArgumentFilesTest {
    @TempDir
    Path directory;

    private static String escaped(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    @Test
    void preservesLiteralsQuotesCommentsAndRecursiveIncludes() throws Exception {
        Path nested = Files.writeString(directory.resolve("nested"), "'hello world' \"a#b\" '' @@literal");
        Path outer = directory.resolve("outer");
        Files.writeString(outer, "first# inline comment\n'@" + escaped(nested) + "' '@" + escaped(nested) + "' '@"
                                 + escaped(outer) + "' last");
        String missing = "@" + directory.resolve("missing");
        assertArrayEquals(new String[]{
                "@", "@literal", missing, "first", "hello world", "a#b", "", "@literal", "last",
                "hello world", "a#b", "", "@literal"},
                ArgumentFiles.expand(new String[]{"@", "@@literal", missing, "@" + outer, "@" + nested}));
    }
}
