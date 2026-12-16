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

import java.io.IOException;
import java.nio.file.Path;

import org.apache.camel.kit.CamelKitMain;
import org.apache.camel.kit.service.DoctorFinding;
import org.apache.camel.kit.service.DoctorRequest;
import org.apache.camel.kit.service.DoctorResult;
import org.apache.camel.kit.service.DoctorService;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;

/**
 * Validate a generated Camel-Kit workspace.
 */
@CommandDefinition(name = "doctor", description = "Validate a generated Camel-Kit workspace", generateHelp = true)
public class DoctorCommand extends CamelKitCommand {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final DoctorService doctorService;

    @Option(parser = KitOptionParser.class, name = "project-dir",
            description = "Workspace directory to validate", defaultValue = ".",
            converter = PathConverter.class)
    Path projectDir;

    @Option(parser = KitOptionParser.class, name = "json",
            description = "Print machine-readable JSON output", hasValue = false)
    boolean json;

    public DoctorCommand(CamelKitMain main) {
        this(main, new DoctorService());
    }

    DoctorCommand(CamelKitMain main, DoctorService doctorService) {
        super(main);
        this.doctorService = doctorService;
    }

    @Override
    public Integer doCall() throws Exception {
        DoctorResult result = doctorService.inspect(new DoctorRequest(projectDir));
        if (json) {
            printer().println(toJson(result));
        } else {
            printText(result);
        }
        return result.hasFailures() ? 1 : 0;
    }

    private void printText(DoctorResult result) {
        printer().println(bold("Camel-Kit Doctor"));
        printer().println("Workspace: " + result.projectDir());
        printer().println();
        for (DoctorFinding finding : result.findings()) {
            printer().println(statusLabel(finding.status()) + " " + finding.category() + " - " + finding.message());
            if (finding.path() != null) {
                printer().println("  Path: " + finding.path());
            }
            printer().println("  Fix:  " + finding.remediation());
        }
        printer().println();
        printer().println(summary(result));
    }

    private String toJson(DoctorResult result) throws IOException {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("projectDir", result.projectDir().toString());
        node.put("status", result.hasFailures() ? "FAIL" : "PASS");
        ObjectNode summary = node.putObject("summary");
        summary.put("pass", result.count(DoctorFinding.Status.PASS));
        summary.put("warn", result.count(DoctorFinding.Status.WARN));
        summary.put("fail", result.count(DoctorFinding.Status.FAIL));
        ArrayNode array = node.putArray("findings");
        for (DoctorFinding finding : result.findings()) {
            ObjectNode findingNode = array.addObject();
            findingNode.put("status", finding.status().name());
            findingNode.put("category", finding.category());
            if (finding.path() == null) {
                findingNode.putNull("path");
            } else {
                findingNode.put("path", finding.path());
            }
            findingNode.put("message", finding.message());
            findingNode.put("remediation", finding.remediation());
        }
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(node);
    }

    private String summary(DoctorResult result) {
        return "Summary: " + result.count(DoctorFinding.Status.PASS)
               + " PASS, " + result.count(DoctorFinding.Status.WARN)
               + " WARN, " + result.count(DoctorFinding.Status.FAIL) + " FAIL";
    }

    private String statusLabel(DoctorFinding.Status status) {
        return switch (status) {
            case PASS -> green("PASS");
            case WARN -> yellow("WARN");
            case FAIL -> red("FAIL");
        };
    }
}
