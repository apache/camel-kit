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
package org.apache.camel.kit.jbang;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CamelJBangPlugin;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.core.common.Plugin;
import org.apache.camel.kit.CamelKitMain;
import org.apache.camel.kit.command.DoctorCommand;
import org.apache.camel.kit.command.HookCommand;
import org.apache.camel.kit.command.InitCommand;
import org.apache.camel.kit.command.TargetCommand;
import org.apache.camel.kit.command.doc.DocCommand;
import org.apache.camel.kit.command.graph.GraphCommand;
import org.apache.camel.kit.command.pipeline.NextIdCommand;
import org.apache.camel.kit.command.plan.PlanCommand;
import org.apache.camel.kit.command.ship.ShipCommand;
import org.apache.camel.kit.output.SystemPrinter;

/**
 * Camel JBang plugin for Camel Kit - Design Apache Camel Integrations with AI
 */
@CamelJBangPlugin(name = "camel-jbang-plugin-kit", firstVersion = "4.24.0")
public class CamelKitPlugin implements Plugin {

    @Override
    public void customize(CommandTree commandLine, CamelJBangMain main) {
        CamelKitMain camelKitMain = new CamelKitMain(new SystemPrinter());
        CommandTree kit = new CommandTree(new KitCommand())
                .addSubcommand("init", new CommandTree(new InitCommand(camelKitMain)))
                .addSubcommand("target", new CommandTree(new TargetCommand()))
                .addSubcommand("doctor", new CommandTree(new DoctorCommand(camelKitMain)))
                .addSubcommand("doc", new CommandTree(new DocCommand()))
                .addSubcommand("hook", new CommandTree(new HookCommand()))
                .addSubcommand("graph", new CommandTree(new GraphCommand()))
                .addSubcommand("plan", new CommandTree(new PlanCommand()))
                .addSubcommand("nextId", new CommandTree(new NextIdCommand()))
                .addSubcommand("ship", new CommandTree(new ShipCommand()));
        commandLine.addSubcommand("kit", kit);
    }
}
