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
package org.apache.camel.kit.graph.parser;

import java.util.function.UnaryOperator;

/**
 * Maven property interpolation, shared by the POM parser and by the discovery that re-resolves a recorded declaration
 * in another module's property context, so both read a POM the same way.
 */
public final class MavenProperties {

    /**
     * A coordinate, version or path is orders of magnitude shorter than this. Anything longer is a chain of references
     * expanding into itself rather than a value a POM meant to declare.
     */
    private static final int MAX_LENGTH = 8192;

    /** References can nest, but a value that is still growing after this many passes is not converging. */
    private static final int MAX_PASSES = 16;

    private MavenProperties() {
    }

    /**
     * Interpolate every {@code ${property}} reference in a value, including a reference that is only part of it such as
     * {@code 2.7.${boot.patch}}. A reference the lookup does not define is left as written, so the caller can still
     * recognise the value as unresolved.
     *
     * @param  value  the declared value, which may be null
     * @param  lookup resolves a property name, returning null when it is not defined
     * @return        the last interpolated value, possibly unresolved, or null for null input or an oversized expansion
     */
    public static String interpolate(String value, UnaryOperator<String> lookup) {
        if (value == null || !value.contains("${")) {
            return value;
        }
        String current = value;
        for (int pass = 0; pass < MAX_PASSES && current.contains("${"); pass++) {
            StringBuilder resolved = new StringBuilder();
            int index = 0;
            while (index < current.length()) {
                int start = current.indexOf("${", index);
                int end = start < 0 ? -1 : current.indexOf('}', start + 2);
                if (end < 0) {
                    if (resolved.length() + current.length() - index > MAX_LENGTH) {
                        return null;
                    }
                    resolved.append(current, index, current.length());
                    break;
                }
                String replacement = lookup.apply(current.substring(start + 2, end));
                if (replacement == null) {
                    replacement = current.substring(start, end + 1);
                }
                if (resolved.length() + (start - index) + replacement.length() > MAX_LENGTH) {
                    return null;
                }
                resolved.append(current, index, start).append(replacement);
                index = end + 1;
            }
            if (current.contentEquals(resolved)) {
                break;
            }
            current = resolved.toString();
        }
        return current;
    }
}
