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
package org.apache.camel.kit.graph.parser.protocol.canary;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.concurrent.atomic.AtomicInteger;

/** In-process URL probe for parser tests; it observes fetch attempts without opening a socket. */
public final class Handler extends URLStreamHandler {

    private static final AtomicInteger REQUESTS = new AtomicInteger();

    public static AtomicInteger requests() {
        return REQUESTS;
    }

    public static void recordRequest() {
        REQUESTS.incrementAndGet();
    }

    @Override
    protected URLConnection openConnection(URL url) {
        return new URLConnection(url) {
            @Override
            public void connect() {
                connected = true;
            }

            @Override
            public java.io.InputStream getInputStream() throws IOException {
                connect();
                recordRequest();
                return new ByteArrayInputStream("entity-body".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        };
    }
}
