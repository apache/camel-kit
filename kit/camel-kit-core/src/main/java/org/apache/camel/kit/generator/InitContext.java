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

import java.nio.file.Path;

import org.apache.camel.kit.config.AgentConfig;
import org.apache.camel.kit.config.CamelCli;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.output.Printer;

public record InitContext(
        AgentConfig agent,
        String agentName,
        Path commandsDir,
        Path skillsDir,
        Path projectDir,
        String commandPrefix,
        DistributionConfig distribution,
        boolean withCitrusMcp,
        Printer printer,
        ManagedFiles files,
        CamelCli cli) {

    public InitContext(
                       AgentConfig agent,
                       String agentName,
                       Path commandsDir,
                       Path skillsDir,
                       Path projectDir,
                       String commandPrefix,
                       DistributionConfig distribution,
                       boolean withCitrusMcp,
                       Printer printer,
                       ManagedFiles files) {
        this(agent, agentName, commandsDir, skillsDir, projectDir, commandPrefix, distribution, withCitrusMcp, printer,
             files, CamelCli.JBANG);
    }

    Path commandStub(String name) {
        return commandsDir.resolve(name + "." + agent.fileFormat());
    }

    Path skillFile(String relative) {
        return files.catalogOutput(skillsDir.resolve(relative));
    }

    public InitContext(
                       AgentConfig agent,
                       String agentName,
                       Path commandsDir,
                       Path skillsDir,
                       Path projectDir,
                       String commandPrefix,
                       DistributionConfig distribution,
                       boolean withCitrusMcp,
                       Printer printer) {
        this(
             agent,
             agentName,
             commandsDir,
             skillsDir,
             projectDir,
             commandPrefix,
             distribution,
             withCitrusMcp,
             printer,
             ManagedFiles.unrestricted(projectDir));
    }

    public InitContext(
                       AgentConfig agent,
                       String agentName,
                       Path commandsDir,
                       Path skillsDir,
                       Path projectDir,
                       String commandPrefix,
                       Printer printer) {
        this(
             agent,
             agentName,
             commandsDir,
             skillsDir,
             projectDir,
             commandPrefix,
             DistributionConfig.loadFromClasspathOrDefaults(),
             false,
             printer);
    }
}
