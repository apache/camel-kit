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

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Signals invalid existing agent configuration that must be reported without starting generation.
 */
public final class InvalidAgentConfigurationException extends IOException {

    public InvalidAgentConfigurationException(String message) {
        super(message);
    }

    public InvalidAgentConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }

    static InvalidAgentConfigurationException cannotRead(Path file, Exception cause) {
        String message = cause instanceof AccessDeniedException
                ? "Permission denied reading " + file + ". Restore read access and retry."
                : "Cannot read " + file + ": " + cause.getMessage();
        return new InvalidAgentConfigurationException(message, cause);
    }

    public static InvalidAgentConfigurationException unreadableDirectory(AccessDeniedException cause) {
        String path = cause.getFile();
        Path parent = path == null ? null : Path.of(path).getParent();
        // Listing a directory without search permission can fail on the first child's attributes.
        if (parent != null && Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS) && !Files.isExecutable(parent)) {
            path = parent.toString();
        }
        return new InvalidAgentConfigurationException(
                "Cannot inspect " + path + ". Restore read and search permissions and retry.", cause);
    }
}
