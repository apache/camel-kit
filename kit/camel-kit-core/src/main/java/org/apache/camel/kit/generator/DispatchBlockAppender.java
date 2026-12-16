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
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.config.AgentDescriptor;
import org.apache.camel.kit.config.AgentRegistry;
import org.apache.camel.kit.util.TemplateUtils;

class DispatchBlockAppender {

    void append(Path skillMdFile, String agentName) throws IOException {
        AgentDescriptor descriptor = AgentRegistry.descriptor(agentName);
        if (descriptor == null) {
            return;
        }
        String dispatchTemplatePath = descriptor.dispatchTemplatePath();
        String dispatchBlock = TemplateUtils.readTemplate(dispatchTemplatePath);
        String existing = Files.readString(skillMdFile);
        AtomicFileWriter.write(skillMdFile, existing + "\n---\n\n" + dispatchBlock);
    }
}
