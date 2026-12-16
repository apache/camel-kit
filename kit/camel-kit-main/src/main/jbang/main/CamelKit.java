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
///usr/bin/env jbang "$0" "$@" ; exit $?

//JAVA 21+
//JAVA_OPTIONS --enable-native-access=ALL-UNNAMED

//REPOS central=https://repo1.maven.org/maven2/,apache_snap=https://repository.apache.org/snapshots
//DEPS org.apache.camel:camel-kit-core:${camel.kit.version:0.4.2-SNAPSHOT}
//DEPS org.apache.camel:camel-kit-packs-mule:${camel.kit.version:0.4.2-SNAPSHOT}
//DEPS org.apache.camel:camel-kit-packs-biztalk:${camel.kit.version:0.4.2-SNAPSHOT}
//DEPS org.apache.camel:camel-kit-packs-camel-upgrade:${camel.kit.version:0.4.2-SNAPSHOT}
//DEPS org.apache.camel:camel-kit-packs-fuse:${camel.kit.version:0.4.2-SNAPSHOT}

package main;

import org.apache.camel.kit.CamelKitMain;

/**
 * JBang entry point for Camel-Kit CLI. Design Apache Camel integrations with AI coding assistants.
 */
public class CamelKit {

    public static void main(String... args) {
        CamelKitMain.run(args);
    }
}
