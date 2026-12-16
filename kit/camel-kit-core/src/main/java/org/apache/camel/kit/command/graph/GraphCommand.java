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
package org.apache.camel.kit.command.graph;

import org.apache.camel.kit.command.CliCommand;
import org.apache.camel.kit.command.HelpCommand;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "graph",
                   description = "Project graph analysis, generation, and visualization",
                   groupCommands = {
                           GraphAnalyzeCommand.class, GraphStatsCommand.class, GraphFindCommand.class,
                           GraphNeighborsCommand.class,
                           GraphPathCommand.class, GraphSubgraphCommand.class, GraphRouteFlowCommand.class,
                           GraphImpactCommand.class, GraphRouteTopologyCommand.class, GraphDeadCodeCommand.class,
                           GraphProjectNormsCommand.class, GraphProjectContextCommand.class,
                           GraphRouteContextCommand.class,
                           GraphMigrationContextCommand.class,
                           GraphGenerateCommand.class, GraphVisualizeCommand.class,
                           HelpCommand.class
                   })
public class GraphCommand extends CliCommand {

    @Override
    public Integer call() {
        out.print(invocation.getHelpInfo());
        return 0;
    }
}
