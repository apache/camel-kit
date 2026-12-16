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

import java.util.Objects;
import java.util.regex.Pattern;

/** A named Camel catalog item that a design or generated route intends to use. */
public record CatalogSubject(Kind kind, String name) implements Comparable<CatalogSubject> {

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9+._-]{0,127}");

    public CatalogSubject {
        Objects.requireNonNull(kind, "kind must not be null");
        if (name == null || !SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Catalog subject name is invalid");
        }
    }

    @Override
    public int compareTo(CatalogSubject other) {
        int kindOrder = kind.compareTo(other.kind);
        return kindOrder != 0 ? kindOrder : name.compareTo(other.name);
    }

    public enum Kind {
        COMPONENT,
        EIP,
        DATAFORMAT,
        LANGUAGE
    }
}
