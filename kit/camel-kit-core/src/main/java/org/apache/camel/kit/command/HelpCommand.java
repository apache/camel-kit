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
package org.apache.camel.kit.command;

import java.util.Arrays;
import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;

@CommandDefinition(name = "help", description = "Display help for a command", generateHelp = true)
public final class HelpCommand extends CliCommand {
    @Arguments
    List<String> commands = List.of();

    @Override
    public Integer call() {
        String path = qualifiedName(parent) + (commands.isEmpty() ? "" : " " + commands.get(0));
        String help = invocation.getHelpInfo(path);
        if (help == null || (!commands.isEmpty() && Arrays.stream(
                parent.getClass().getAnnotation(CommandDefinition.class).groupCommands())
                .noneMatch(type -> type.getAnnotation(CommandDefinition.class).name().equals(commands.get(0))))) {
            throw new UsageException("Unknown command: " + path);
        }
        out.print(help);
        return 0;
    }
}
