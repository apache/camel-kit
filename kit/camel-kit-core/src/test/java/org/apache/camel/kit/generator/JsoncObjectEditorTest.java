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
package org.apache.camel.kit.generator;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsoncObjectEditorTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    @Timeout(5)
    void rejectsUnterminatedBlockComment() {
        assertThrows(IllegalArgumentException.class,
                () -> new JsoncObjectEditor("{ /* never closed\n  \"a\": 1 }"));
    }

    @Test
    void rejectsTruncatedObject() {
        assertThrows(IllegalArgumentException.class, () -> new JsoncObjectEditor("{\"a\": "));
        assertThrows(IllegalArgumentException.class, () -> new JsoncObjectEditor("{\"a\": {\"b\": 1"));
    }

    @Test
    void expandedValuesKeepTheMemberIndentation() {
        JsoncObjectEditor editor = new JsoncObjectEditor("{\n  \"permission\": \"deny\",\n  \"mcp\": {}\n}\n");
        ObjectNode expanded = JSON.createObjectNode();
        expanded.put("*", "deny");

        editor.replaceRootMemberValue("permission", expanded);

        assertEquals("{\n  \"permission\": {\n    \"*\" : \"deny\"\n  },\n  \"mcp\": {}\n}\n", editor.content());
    }

    @Test
    void removingAMemberRemovesItsWholeLine() {
        JsoncObjectEditor editor = new JsoncObjectEditor(
                "{\n  \"permission\": {\n    \"custom\": \"deny\",\n    \"camel_*\": \"allow\"\n  }\n}\n");

        editor.removeObjectMembers("permission", List.of("camel_*").iterator());

        assertEquals("{\n  \"permission\": {\n    \"custom\": \"deny\"\n  }\n}\n", editor.content());
    }

    @Test
    void removingMembersThatShareALineRemovesTheLine() {
        JsoncObjectEditor editor = new JsoncObjectEditor(
                "{\n  \"permission\": {\n    \"camel_a\": \"allow\", /* c */ \"camel_b\": \"allow\",\n"
                                                         + "    \"custom\": \"deny\"\n  }\n}\n");

        editor.removeObjectMembers("permission", List.of("camel_a", "camel_b").iterator());

        assertEquals("{\n  \"permission\": {\n    /* c */\n    \"custom\": \"deny\"\n  }\n}\n", editor.content());
    }

    @Test
    void removingAMemberKeepsItsCommentsOnTheirOwnLine() {
        JsoncObjectEditor editor = new JsoncObjectEditor(
                "{\n  \"permission\": {\n    \"camel_*\": /* keep */ \"allow\",\n    \"custom\": \"deny\"\n  }\n}\n");

        editor.removeObjectMembers("permission", List.of("camel_*").iterator());

        assertEquals("{\n  \"permission\": {\n    /* keep */\n    \"custom\": \"deny\"\n  }\n}\n", editor.content());
    }
}
