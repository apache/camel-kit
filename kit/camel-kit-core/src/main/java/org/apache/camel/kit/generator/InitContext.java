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
