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

import org.apache.camel.kit.command.HelpAwareCommand;
import org.apache.camel.kit.command.KitOptionParser;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;

@CommandDefinition(name = "kit", description = "Design Apache Camel Integrations with AI", generateHelp = true)
public class KitCommand extends HelpAwareCommand {
    @Option(parser = KitOptionParser.class, name = "version", shortName = 'V',
            hasValue = false, description = "Print version information")
    private boolean versionRequested;

    @Override
    public Integer call() throws Exception {
        if (versionRequested) {
            for (String version : new KitVersionProvider().getVersion()) {
                out.println(version);
            }
        } else {
            out.print(invocation.getHelpInfo());
        }
        return 0;
    }
}
