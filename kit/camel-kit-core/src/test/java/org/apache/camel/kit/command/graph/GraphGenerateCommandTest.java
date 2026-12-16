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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.apache.camel.kit.CommandRunner;
import org.apache.camel.kit.graph.GraphSerializer;
import org.apache.camel.kit.workflow.SkillCatalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class GraphGenerateCommandTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path tempDir;

    @Test
    void generatesGraphFile() throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"),
                "<project><modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>test</artifactId><version>1.0</version></project>");
        Path out = tempDir.resolve(".camel-kit/project-graph.json");
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new GraphGenerateCommand());
        cl.setErr(new PrintWriter(err));
        assertEquals(0, cl.execute("--project-dir", tempDir.toString(), "-o", out.toString()));
        assertTrue(Files.exists(out));
    }

    @Test
    void customOutputPath() throws Exception {
        Path out = tempDir.resolve("custom/graph.json");
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new GraphGenerateCommand());
        cl.setErr(new PrintWriter(err));
        assertEquals(0, cl.execute("--project-dir", tempDir.toString(), "-o", out.toString()));
        assertTrue(Files.exists(out));
    }

    @Test
    void asksForOneMigrationSourceAndBuildsOnlyTheSelectedScope() throws Exception {
        Path mule = Files.createDirectories(tempDir.resolve("apps/mule"));
        Files.writeString(mule.resolve("flow.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='orders'/></mule>");
        Path bizTalk = Files.createDirectories(tempDir.resolve("apps/biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                bizTalk.resolve("orders.odx"));
        Path out = tempDir.resolve(".camel-kit/project-graph.json");

        StringWriter ambiguous = new StringWriter();
        CommandRunner first = new CommandRunner(new GraphGenerateCommand());
        first.setErr(new PrintWriter(ambiguous));
        assertEquals(1, first.execute("--project-dir", tempDir.toString(), "-o", out.toString()));
        assertTrue(ambiguous.toString().contains("Multiple migration sources detected"), ambiguous.toString());
        assertFalse(Files.exists(out), "Ambiguous detection must not write a mixed graph");

        StringWriter selected = new StringWriter();
        CommandRunner second = new CommandRunner(new GraphGenerateCommand());
        second.setErr(new PrintWriter(selected));
        assertEquals(0, second.execute("--project-dir", tempDir.toString(), "--source-platform", "mule",
                "-o", out.toString()), selected.toString());
        var graph = GraphSerializer.read(out);
        assertTrue(graph.hasNode("mule-flow:orders"));
        assertFalse(graph.hasNode("biztalk-orch:MyApp.Orchestrations.OrderProcessOrchestration"));

        StringWriter requiredParser = new StringWriter();
        CommandRunner third = new CommandRunner(new GraphGenerateCommand());
        third.setErr(new PrintWriter(requiredParser));
        assertEquals(0, third.execute("--project-dir", tempDir.toString(), "--source-platform", "mule",
                "--require-parser", "mule-xml", "-o", out.toString()), requiredParser.toString());
        var requiredGraph = GraphSerializer.read(out);
        assertTrue(requiredGraph.hasNode("mule-flow:orders"));
        assertFalse(requiredGraph.hasNode("biztalk-orch:MyApp.Orchestrations.OrderProcessOrchestration"),
                "--require-parser must retain the selected family scope");

        Path configDir = Files.createDirectories(tempDir.resolve(".camel-kit"));
        Files.writeString(configDir.resolve("config.properties"),
                "project.sourcePlatform=mule\nproject.sourcePath=apps/mule\n");
        StringWriter configured = new StringWriter();
        CommandRunner fourth = new CommandRunner(new GraphGenerateCommand());
        fourth.setErr(new PrintWriter(configured));
        assertEquals(0, fourth.execute("--project-dir", tempDir.toString(), "-o", out.toString()),
                configured.toString());
        var configuredGraph = GraphSerializer.read(out);
        assertTrue(configuredGraph.hasNode("mule-flow:orders"));
        assertFalse(configuredGraph.hasNode("biztalk-orch:MyApp.Orchestrations.OrderProcessOrchestration"),
                "An initialized workspace's selected migration must be reused by graph generate");

        StringWriter override = new StringWriter();
        CommandRunner explicit = new CommandRunner(new GraphGenerateCommand());
        explicit.setErr(new PrintWriter(override));
        assertEquals(0, explicit.execute("--project-dir", tempDir.toString(), "--source-platform", "biztalk",
                "-o", out.toString()), override.toString());
        var explicitlySelected = GraphSerializer.read(out);
        assertTrue(explicitlySelected.hasNode("biztalk-orch:MyApp.Orchestrations.OrderProcessOrchestration"));
        assertFalse(explicitlySelected.hasNode("mule-flow:orders"),
                "An explicit source choice must override the initialized workspace choice");

        Files.writeString(tempDir.resolve(".camel-kit/config.properties"),
                "project.sourcePlatform=biztalk\nproject.sourcePath=apps/biztalk\n");
        String oldGraph = Files.readString(out);
        Files.move(bizTalk, tempDir.resolve("apps/biztalk-moved"));
        Path otherBizTalk = Files.createDirectories(tempDir.resolve("apps/other-biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                otherBizTalk.resolve("other.odx"));
        StringWriter missingScope = new StringWriter();
        CommandRunner missing = new CommandRunner(new GraphGenerateCommand());
        missing.setErr(new PrintWriter(missingScope));
        assertEquals(1, missing.execute("--project-dir", tempDir.toString(), "-o", out.toString()));
        assertTrue(missingScope.toString().contains("saved migration source directory"), missingScope.toString());
        assertEquals(oldGraph, Files.readString(out), "A missing saved scope must preserve the previous graph");
    }

    @Test
    void mixedMigrationPromptShowsMuleExportScopeRatherThanAggregatorRoot() throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>workspace</artifactId><version>1</version><packaging>pom</packaging></project>
                """);
        Path apps = Files.createDirectories(tempDir.resolve("export/apps"));
        Files.writeString(apps.resolve("flows.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='apps'/></mule>");
        Path jobs = Files.createDirectories(tempDir.resolve("export/jobs"));
        Files.writeString(jobs.resolve("flows.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='jobs'/></mule>");
        Path bizTalk = Files.createDirectories(tempDir.resolve("biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                bizTalk.resolve("orders.odx"));
        Path out = tempDir.resolve(".camel-kit/project-graph.json");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));

        assertEquals(1, command.execute("--project-dir", tempDir.toString(), "-o", out.toString()));
        assertTrue(err.toString().contains("mule (")
                && err.toString().contains(tempDir.resolve("export").toString()), err.toString());
        assertFalse(err.toString().contains(tempDir.toString() + ")"), err.toString());
    }

    @Test
    void camelUpgradeAndFuseCandidatesAreDetectedPerModuleAndSelectedScopeIsPreserved() throws Exception {
        Path legacyFuse = Files.createDirectories(tempDir.resolve("legacy-fuse"));
        Files.writeString(legacyFuse.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>legacy-fuse</artifactId><version>1</version>
                <properties><camel.version>2.23.2</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                <groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                <version>7.11.1</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement></project>
                """);
        Path fuseRoutes = Files.createDirectories(legacyFuse.resolve("src/main/resources"));
        Files.writeString(fuseRoutes.resolve("fuse.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="fuse-route"><from uri="direct:fuse"/></route>
                </camelContext>
                """);

        Path modern = Files.createDirectories(tempDir.resolve("modern-camel"));
        Files.writeString(modern.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>modern-camel</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                <version>3.22.0</version></dependency></dependencies></project>
                """);
        Path modernRoutes = Files.createDirectories(modern.resolve("src/main/resources"));
        Files.writeString(modernRoutes.resolve("modern.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="upgrade-route"><from uri="direct:modern"/></route>
                </camelContext>
                """);

        Path out = tempDir.resolve("graph.json");
        StringWriter autoError = new StringWriter();
        CommandRunner automatic = new CommandRunner(new GraphGenerateCommand());
        automatic.setErr(new PrintWriter(autoError));
        assertEquals(1, automatic.execute("--project-dir", tempDir.toString(), "-o", out.toString()));
        assertTrue(autoError.toString().contains("Multiple migration sources detected"), autoError.toString());
        assertTrue(autoError.toString().contains("fuse"), autoError.toString());
        assertTrue(autoError.toString().contains("camel-upgrade"), autoError.toString());

        StringWriter selectedError = new StringWriter();
        CommandRunner selected = new CommandRunner(new GraphGenerateCommand());
        selected.setErr(new PrintWriter(selectedError));
        assertEquals(0, selected.execute("--project-dir", tempDir.toString(), "--source-platform", "camel-upgrade",
                "-o", out.toString()), selectedError.toString());
        var graph = GraphSerializer.read(out);
        assertTrue(graph.hasNode("route:upgrade-route"));
        assertFalse(graph.hasNode("route:fuse-route"));
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))));
    }

    @Test
    void explicitFuseSelectionRefusesSeveralModulesInsteadOfWideningToWorkspace(@TempDir Path tempDir)
            throws Exception {
        for (String module : List.of("billing", "orders")) {
            Path app = Files.createDirectories(tempDir.resolve(module));
            Files.writeString(app.resolve("pom.xml"), """
                    <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                    <artifactId>fuse-app</artifactId><version>1</version><dependencyManagement><dependencies>
                    <dependency><groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                    <version>7.11.1</version><type>pom</type><scope>import</scope></dependency>
                    </dependencies></dependencyManagement></project>
                    """);
            Path routes = Files.createDirectories(app.resolve("src/main/resources"));
            Files.writeString(routes.resolve("routes.xml"), """
                    <camelContext xmlns="http://camel.apache.org/schema/spring">
                      <route id="%s-route"><from uri="direct:start"/></route>
                    </camelContext>
                    """.replace("%s", module));
        }
        Path modern = Files.createDirectories(tempDir.resolve("new-app"));
        Files.writeString(modern.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>modern</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                <version>4.12.0</version></dependency></dependencies></project>
                """);
        Path routes = Files.createDirectories(modern.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="modern-only"><from uri="direct:modern"/></route>
                </camelContext>
                """);

        Path out = tempDir.resolve("graph.json");
        Files.writeString(out, "previous graph");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(1, command.execute("--project-dir", tempDir.toString(), "--source-platform", "fuse",
                "-o", out.toString()));
        assertTrue(err.toString().contains("Several fuse application modules"), err.toString());
        assertEquals("previous graph", Files.readString(out));
    }

    @Test
    void fuseBomWithoutRoutesKeepsItsPomScopeAndExcludesModernSibling(@TempDir Path tempDir) throws Exception {
        Path legacy = Files.createDirectories(tempDir.resolve("legacy"));
        Files.writeString(legacy.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>legacy-fuse</artifactId><version>1</version><dependencyManagement><dependencies>
                <dependency><groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                <version>7.11.1</version><type>pom</type><scope>import</scope></dependency>
                </dependencies></dependencyManagement></project>
                """);
        Path modern = Files.createDirectories(tempDir.resolve("modern"));
        Files.writeString(modern.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>modern</artifactId><version>1</version><dependencies>
                <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                <version>4.12.0</version></dependency></dependencies></project>
                """);
        Path routes = Files.createDirectories(modern.resolve("src/main/resources"));
        Files.writeString(routes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="modern-only"><from uri="direct:modern"/></route>
                </camelContext>
                """);

        Path out = tempDir.resolve("graph.json");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(0, command.execute("--project-dir", tempDir.toString(), "--source-platform", "fuse",
                "-o", out.toString()), err.toString());
        var graph = GraphSerializer.read(out);
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))));
        assertFalse(graph.hasNode("route:modern-only"));
    }

    @Test
    void aggregatorFuseBomDoesNotExpandIntoUnrelatedApplications(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>aggregator</artifactId><version>1</version><packaging>pom</packaging>
                <dependencyManagement><dependencies><dependency><groupId>org.jboss.redhat-fuse</groupId>
                <artifactId>fuse-springboot-bom</artifactId><version>7.11.1</version><type>pom</type>
                <scope>import</scope></dependency></dependencies></dependencyManagement></project>
                """);
        for (String module : List.of("legacy", "modern")) {
            Path app = Files.createDirectories(tempDir.resolve(module));
            String artifact = module.equals("legacy") ? "camel-core" : "camel-main";
            String version = module.equals("legacy") ? "3.22.0" : "4.12.0";
            Files.writeString(app.resolve("pom.xml"), String.format(Locale.ROOT, """
                    <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                    <artifactId>%s</artifactId><version>1</version><dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>%s</artifactId><version>%s</version>
                    </dependency></dependencies></project>
                    """, module, artifact, version));
            Path source = Files.createDirectories(app.resolve("src/main/resources"));
            Files.writeString(source.resolve("routes.xml"), """
                    <camelContext xmlns="http://camel.apache.org/schema/spring">
                      <route id="%s-only"><from uri="direct:start"/></route>
                    </camelContext>
                    """.replace("%s", module));
        }

        Path out = tempDir.resolve("graph.json");
        Files.writeString(out, "previous graph");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(1, command.execute("--project-dir", tempDir.toString(), "--source-platform", "fuse",
                "-o", out.toString()));
        assertTrue(err.toString().contains("No application module for migration source fuse"), err.toString());
        assertEquals("previous graph", Files.readString(out));
    }

    @Test
    void selectedMuleGraphKeepsProjectRootAndResourceFiles() throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>orders</artifactId><version>1</version></project>
                """);
        Path mule = Files.createDirectories(tempDir.resolve("src/main/mule"));
        Files.writeString(mule.resolve("order.xml"),
                """
                        <mule xmlns="http://www.mulesoft.org/schema/mule/core" xmlns:ee="http://www.mulesoft.org/schema/mule/ee/core">
                          <flow name="orders"><ee:transform><ee:set-payload resource="classpath:helper.dwl"/></ee:transform></flow>
                        </mule>
                        """);
        Files.writeString(Files.createDirectories(tempDir.resolve("src/main/resources")).resolve("helper.dwl"),
                "%dw 2.0\n%output application/json\n---\n{ id: payload.id }\n");
        Path out = tempDir.resolve(".camel-kit/project-graph.json");

        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(0, command.execute("--project-dir", tempDir.toString(), "--source-platform", "mule",
                "-o", out.toString()), err.toString());
        var graph = GraphSerializer.read(out);
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))));
        assertTrue(graph.getNode("dataweave:helper.dwl").properties().get("file")
                .equals("src/main/resources/helper.dwl"));
        var metadata = JSON.readTree(out.toFile());
        assertEquals(tempDir.toAbsolutePath().normalize().toString(), metadata.path("projectRoot").asText(),
                "projectRoot must advertise the root against which graph file paths resolve");
    }

    @Test
    void selectedMuleScopeUsesItsOwningMavenModuleAndExcludesSiblingApplication(@TempDir Path tempDir)
            throws Exception {
        Path muleApp = Files.createDirectories(tempDir.resolve("mule-app"));
        Files.writeString(muleApp.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>mule-app</artifactId><version>1</version></project>
                """);
        Path mule = Files.createDirectories(muleApp.resolve("src/main/mule"));
        Files.writeString(mule.resolve("order.xml"),
                """
                        <mule xmlns="http://www.mulesoft.org/schema/mule/core" xmlns:ee="http://www.mulesoft.org/schema/mule/ee/core">
                          <flow name="orders"><ee:transform><ee:set-payload resource="classpath:helper.dwl"/></ee:transform></flow>
                        </mule>
                        """);
        Files.writeString(Files.createDirectories(muleApp.resolve("src/main/resources")).resolve("helper.dwl"),
                "%dw 2.0\n%output application/json\n---\n{ id: payload.id }\n");

        Path camelApp = Files.createDirectories(tempDir.resolve("camel-app"));
        Files.writeString(camelApp.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>camel-app</artifactId><version>1</version></project>
                """);
        Path camelRoutes = Files.createDirectories(camelApp.resolve("src/main/resources"));
        Files.writeString(camelRoutes.resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="unrelated-camel"><from uri="direct:start"/></route>
                </camelContext>
                """);

        Path out = tempDir.resolve(".camel-kit/project-graph.json");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(0, command.execute("--project-dir", tempDir.toString(), "--source-platform", "mule",
                "-o", out.toString()), err.toString());

        var graph = GraphSerializer.read(out);
        assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "mule-app".equals(node.properties().get("artifactId"))
                        && "pom.xml".equals(node.properties().get("file"))));
        assertFalse(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "camel-app".equals(node.properties().get("artifactId"))));
        assertTrue(graph.hasNode("mule-flow:orders"));
        assertEquals("src/main/resources/helper.dwl",
                graph.getNode("dataweave:helper.dwl").properties().get("file"));
        assertFalse(graph.hasNode("route:unrelated-camel"));
        var metadata = JSON.readTree(out.toFile());
        Path graphRoot = Path.of(metadata.path("projectRoot").asText());
        assertEquals(muleApp.toAbsolutePath().normalize(), graphRoot);
        assertTrue(Files.isRegularFile(graphRoot.resolve("pom.xml")));
        assertTrue(Files.isRegularFile(graphRoot.resolve("src/main/resources/helper.dwl")));
    }

    @Test
    void rootLevelMuleFlowKeepsNestedFlowsInSelectedScope(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("root.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='root-flow'/></mule>");
        Path jobs = Files.createDirectories(tempDir.resolve("jobs"));
        Files.writeString(jobs.resolve("billing.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='billing-flow'/></mule>");
        Path out = tempDir.resolve(".camel-kit/project-graph.json");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));

        assertEquals(0, command.execute("--project-dir", tempDir.toString(), "--source-platform", "mule",
                "-o", out.toString()), err.toString());
        var graph = GraphSerializer.read(out);
        assertTrue(graph.hasNode("mule-flow:root-flow"));
        assertTrue(graph.hasNode("mule-flow:billing-flow"));
    }

    @Test
    void savedBizTalkScopeSkipsSiblingPomAndKeepsBindingsInSiblingDirectory(@TempDir Path tempDir) throws Exception {
        Path app = Files.createDirectories(tempDir.resolve("apps/biztalk"));
        Path orchestrations = Files.createDirectories(app.resolve("orchestrations"));
        Path bindings = Files.createDirectories(app.resolve("bindings"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                orchestrations.resolve("SimpleOrchestration.odx"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/PortBindings.xml"),
                bindings.resolve("PortBindings.xml"));
        Path configDir = Files.createDirectories(tempDir.resolve(".camel-kit"));
        Files.writeString(configDir.resolve("config.properties"),
                "project.sourcePlatform=biztalk\nproject.sourcePath=apps/biztalk\n");
        Path unrelated = Files.createDirectories(tempDir.resolve("apps/unrelated"));
        Files.writeString(unrelated.resolve("pom.xml"), "<project><broken>");

        Path out = tempDir.resolve(".camel-kit/project-graph.json");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(0, command.execute("--project-dir", tempDir.toString(), "-o", out.toString()), err.toString());

        var graph = GraphSerializer.read(out);
        assertTrue(graph.hasNode("biztalk-adapter:ReceiveLocation_FileOrders"));
        assertTrue(graph.hasNode("biztalk-adapter:SendPort_Invoices"));
        assertFalse(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))));
        assertEquals("bindings/PortBindings.xml",
                graph.getNode("biztalk-adapter:ReceiveLocation_FileOrders").properties().get("file"));
        assertEquals(app.toAbsolutePath().normalize().toString(), JSON.readTree(out.toFile())
                .path("projectRoot").asText());
    }

    @Test
    void aSavedScopeKeepsTheMavenMetadataTheModuleInheritsFromTheReactor(@TempDir Path tempDir) throws Exception {
        // Regenerating a graph for a saved scope reads only that module, but Maven resolves it against the
        // reactor parent that declares the scope. Rebuilding must not quietly change what init recorded.
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId>
                <artifactId>platform</artifactId><version>1</version><packaging>pom</packaging>
                <modules><module>orders</module><module>reporting</module></modules>
                <dependencyManagement><dependencies><dependency><groupId>example</groupId>
                  <artifactId>orders</artifactId><version>1</version><scope>test</scope>
                </dependency></dependencies></dependencyManagement></project>
                """);
        Files.writeString(Files.createDirectories(tempDir.resolve("orders")).resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>orders</artifactId>
                </project>
                """);
        Path reporting = Files.createDirectories(tempDir.resolve("reporting"));
        Files.writeString(reporting.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion>
                  <parent><groupId>example</groupId><artifactId>platform</artifactId><version>1</version>
                    <relativePath>../pom.xml</relativePath></parent><artifactId>reporting</artifactId>
                  <dependencies>
                    <dependency><groupId>example</groupId><artifactId>orders</artifactId></dependency>
                    <dependency><groupId>org.apache.camel.springboot</groupId>
                      <artifactId>camel-spring-boot-starter</artifactId><version>3.20.0</version></dependency>
                  </dependencies>
                </project>
                """);
        Files.writeString(Files.createDirectories(reporting.resolve("src/main/resources")).resolve("routes.xml"), """
                <camelContext xmlns="http://camel.apache.org/schema/spring">
                  <route id="reporting-route"><from uri="direct:start"/></route>
                </camelContext>
                """);
        Files.writeString(Files.createDirectories(tempDir.resolve(".camel-kit")).resolve("config.properties"),
                "project.sourcePlatform=camel-upgrade\nproject.sourcePath=reporting\n");

        Path out = tempDir.resolve(".camel-kit/project-graph.json");
        StringWriter err = new StringWriter();
        CommandRunner command = new CommandRunner(new GraphGenerateCommand());
        command.setErr(new PrintWriter(err));
        assertEquals(0, command.execute("--project-dir", tempDir.toString(), "-o", out.toString()), err.toString());

        var graph = GraphSerializer.read(out);
        assertEquals("test", graph.getEdges().stream()
                .filter(edge -> edge.to().equals("maven:example:orders"))
                .map(edge -> edge.properties().get("scope"))
                .findFirst().orElse(null),
                () -> "The inherited scope must survive the rebuild: " + graph.getEdges());
        // The POMs above the scope are resolution context only: they contribute no module of their own, and no
        // provenance reaching outside the selected directory.
        assertFalse(graph.hasNode("maven:example:platform"),
                "The reactor parent must not become a module of the scoped graph");
        graph.getNodes().values().forEach(node -> {
            String file = node.properties().get("file");
            assertFalse(file != null && file.startsWith(".."),
                    () -> "Provenance must stay inside the selected scope: " + node);
        });
    }

    @Test
    void savedFamilyWithoutSourcePathIsReusedInAMixedWorkspace() throws Exception {
        Path mule = Files.createDirectories(tempDir.resolve("apps/mule"));
        Files.writeString(mule.resolve("flow.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='orders'/></mule>");
        Path bizTalk = Files.createDirectories(tempDir.resolve("apps/biztalk"));
        Files.copy(Path.of("../camel-kit-graph/src/test/resources/testdata/biztalk/SimpleOrchestration.odx"),
                bizTalk.resolve("orders.odx"));
        Files.writeString(Files.createDirectories(tempDir.resolve(".camel-kit")).resolve("config.properties"),
                "project.sourcePlatform=biztalk\n");
        Path out = tempDir.resolve(".camel-kit/project-graph.json");

        StringWriter err = new StringWriter();
        CommandRunner cli = new CommandRunner(new GraphGenerateCommand());
        cli.setErr(new PrintWriter(err));
        assertEquals(0, cli.execute("--project-dir", tempDir.toString(), "-o", out.toString()), err.toString());
        var graph = GraphSerializer.read(out);
        assertTrue(graph.hasNode("biztalk-orch:MyApp.Orchestrations.OrderProcessOrchestration"));
        assertFalse(graph.hasNode("mule-flow:orders"),
                "A saved family without a saved path (Kit 0.4.1 config) must still decide the migration");
    }

    @Test
    void explicitFamilyCannotReactivateProvidersOmittedFromTheDistribution() throws Exception {
        Files.writeString(tempDir.resolve("order.xml"),
                "<mule xmlns='http://www.mulesoft.org/schema/mule/core'><flow name='orders'/></mule>");
        var catalog = SkillCatalog.forPacks(java.util.List.of("biztalk", "developer-tasks"));

        StringWriter selectedError = new StringWriter();
        CommandRunner selected = new CommandRunner(new GraphGenerateCommand(() -> catalog));
        selected.setErr(new PrintWriter(selectedError));
        assertEquals(1, selected.execute("--project-dir", tempDir.toString(), "--source-platform", "mule"));
        assertTrue(selectedError.toString().contains("Unknown migration source platform"), selectedError.toString());

        StringWriter parserError = new StringWriter();
        CommandRunner required = new CommandRunner(new GraphGenerateCommand(() -> catalog));
        required.setErr(new PrintWriter(parserError));
        assertEquals(1, required.execute("--project-dir", tempDir.toString(), "--require-parser", "mule-xml"));
        assertTrue(parserError.toString().contains("unavailable in this distribution"), parserError.toString());
    }

    @Test
    void camelUpgradeAndFusePacksSelectStandardCamelParsers(@TempDir Path tempDir) throws Exception {
        record Fixture(String name, String family, String coordinates) {
        }
        for (Fixture fixture : java.util.List.of(
                new Fixture("camel2", "camel-upgrade", "<camel.version>2.25.4</camel.version>"),
                new Fixture("camel3", "camel-upgrade", "<camel.version>3.20.2</camel.version>"),
                new Fixture("fuse6", "fuse", "<version>6.3.0</version>"),
                new Fixture("fuse7", "fuse", "<version>7.11.1</version>"))) {
            Path project = Files.createDirectories(tempDir.resolve(fixture.name()));
            String pom;
            if (fixture.family().equals("fuse")) {
                pom = String.format(Locale.ROOT, """
                        <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>%s</artifactId>
                        <version>1</version><dependencyManagement><dependencies><dependency>
                        <groupId>org.jboss.redhat-fuse</groupId><artifactId>fuse-springboot-bom</artifactId>
                        %s<type>pom</type><scope>import</scope></dependency></dependencies></dependencyManagement>
                        <dependencies><dependency><groupId>org.apache.camel.springboot</groupId>
                        <artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies></project>
                        """, fixture.name(), fixture.coordinates());
            } else {
                pom = String.format(Locale.ROOT, """
                        <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>%s</artifactId>
                        <version>1</version><properties>%s</properties><dependencies><dependency>
                        <groupId>org.apache.camel</groupId><artifactId>camel-core</artifactId>
                        <version>${camel.version}</version></dependency></dependencies></project>
                        """, fixture.name(), fixture.coordinates());
            }
            Files.writeString(project.resolve("pom.xml"), pom);
            Path routes = Files.createDirectories(project.resolve("src/main/resources"));
            Files.writeString(routes.resolve("routes.xml"), """
                    <camelContext xmlns="http://camel.apache.org/schema/spring">
                      <route id="%s-route"><from uri="direct:start"/></route>
                    </camelContext>
                    """.replace("%s", fixture.name()));

            Path out = project.resolve(".camel-kit/project-graph.json");
            StringWriter err = new StringWriter();
            CommandRunner command = new CommandRunner(new GraphGenerateCommand());
            command.setErr(new PrintWriter(err));
            assertEquals(0, command.execute("--project-dir", project.toString(), "--source-platform", fixture.family(),
                    "-o", out.toString()), fixture.name() + ": " + err);
            var graph = GraphSerializer.read(out);
            assertTrue(graph.hasNode("route:" + fixture.name() + "-route"),
                    fixture.name() + " must use the built-in Camel route parser");
            assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.MAVEN_ARTIFACT).stream()
                    .anyMatch(node -> "pom.xml".equals(node.properties().get("file"))),
                    fixture.name() + " must keep the owning Maven POM in the graph");
            if (fixture.family().equals("fuse")) {
                assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                        .anyMatch(node -> "fuse-springboot-bom".equals(node.properties().get("artifactId"))
                                && fixture.coordinates().contains(node.properties().get("version"))));
            } else {
                assertTrue(graph.findByType(org.apache.camel.kit.graph.model.NodeType.CONFIG_PROPERTY).stream()
                        .anyMatch(node -> "camel.version".equals(node.properties().get("name"))
                                && fixture.coordinates().contains(node.properties().get("value"))));
            }
        }
    }
}
