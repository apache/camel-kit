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
package org.apache.camel.kit.ship;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.ship.resolver.ShipMavenResolver;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ResolverClasspathIsolationTest {

    @Test
    void productionDependencyExposesOnlyTheCamelKitResolverBoundary() throws Exception {
        ClassLoader loader = ShipMavenResolver.class.getClassLoader();
        String pom = Files.readString(Path.of(System.getProperty("basedir"), "pom.xml"));
        int artifact = pom.indexOf("<artifactId>camel-kit-ship-resolver</artifactId>");
        int start = pom.lastIndexOf("<dependency>", artifact);
        int end = pom.indexOf("</dependency>", artifact);
        String resolverDependency = pom.substring(start, end);

        assertSame(loader, Class.forName(ShipMavenResolver.class.getName(), false, loader).getClassLoader());
        assertTrue(resolverDependency.contains("<groupId>*</groupId>"));
        assertTrue(resolverDependency.contains("<artifactId>*</artifactId>"));
        assertFalse(resolverDependency.contains("<scope>test</scope>"));
    }
}
