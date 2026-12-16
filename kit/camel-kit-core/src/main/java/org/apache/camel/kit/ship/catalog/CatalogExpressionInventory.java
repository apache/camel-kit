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
package org.apache.camel.kit.ship.catalog;

import java.util.Locale;
import java.util.Set;

import org.apache.camel.kit.ship.expression.ShipExpressionPolicy;

/** Union of exact, reviewed Camel YAML selectors layered over Ship's bounded Simple expression gate. */
public final class CatalogExpressionInventory {

    public static final String SIMPLE = "simple";
    public static final String GENERIC = "language";
    public static final String METHOD = "method";

    private static final Set<String> YAML_ALIASES = Set.of(
            "constant", "csimple", "datasonnet", "exchangeProperty", "groovy", "header",
            "hl7terser", "jactl", "java", "joor", "jq", "js", "jsonpath", GENERIC, METHOD, "mvel",
            "ognl", "python", "ref", SIMPLE, "spel", "tokenize", "variable", "wasm", "xpath",
            "xquery", "xtokenize");
    private static final Set<String> CATALOG_LANGUAGES = Set.of(
            "bean", "constant", "csimple", "datasonnet", "exchangeProperty", "file", "groovy",
            "header", "hl7terser", "jactl", "java", "joor", "jq", "js", "jsonpath", "mvel", "ognl",
            "python", "ref", SIMPLE, "spel", "tokenize", "variable", "wasm", "xpath", "xquery",
            "xtokenize");

    private CatalogExpressionInventory() {
    }

    public static Set<String> yamlAliases() {
        return YAML_ALIASES;
    }

    public static Set<String> catalogLanguages() {
        return CATALOG_LANGUAGES;
    }

    public static boolean isKnownAlias(String value) {
        return YAML_ALIASES.contains(value) || CATALOG_LANGUAGES.contains(value);
    }

    public static boolean isRejectedAlias(String value) {
        return isKnownAlias(value) && !SIMPLE.equals(value) && !GENERIC.equals(value);
    }

    public static boolean isNonExactAlias(String value) {
        if (value == null || isKnownAlias(value)) {
            return false;
        }
        String normalized = normalize(value);
        return YAML_ALIASES.stream().anyMatch(alias -> normalize(alias).equals(normalized))
                || CATALOG_LANGUAGES.stream().anyMatch(alias -> normalize(alias).equals(normalized));
    }

    /** Syntax permission only; the exact runtime launcher remains the compatibility authority. */
    public static boolean isSafeSimple(String value) {
        return ShipExpressionPolicy.isSafeSimple(value);
    }

    private static String normalize(String value) {
        return value.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
    }
}
