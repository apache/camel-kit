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
package org.apache.camel.kit.command.doc;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.CommandRunner;
import org.apache.camel.kit.doc.FrontmatterHandler;
import org.apache.camel.kit.doc.GeneratedInfo;
import org.apache.camel.kit.doc.StalenessInfo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DocCommandsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    private Path writeDoc(String filename, String content) throws Exception {
        Path file = tempDir.resolve(filename);
        Files.writeString(file, content);
        return file;
    }

    private String runCheck(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new DocCheckCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        int code = cl.execute(args);
        assertEquals(0, code, "Check failed: " + err);
        return out.toString().trim();
    }

    private int runCheckExpectError(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new DocCheckCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        return cl.execute(args);
    }

    private int runStale(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new DocStaleCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        return cl.execute(args);
    }

    private int runUnstale(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new DocUnstaleCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        return cl.execute(args);
    }

    @Test
    @Tag("cli-compat")
    void bareValidationPreservesTheActiveMigrationAndScopedValidationPublishesToTheSelectedPipeline() throws Exception {
        String id = "001-orders";
        Path pipeline = Files.createDirectories(tempDir.resolve("docs/camel-kit").resolve(id));
        Path state = Files.createDirectories(tempDir.resolve(".camel-kit")).resolve("pipeline.json");
        String original = "{\"activePipeline\":\"001-orders\",\"mode\":\"manual\"}";
        Files.writeString(state, original);
        Path report = Files.writeString(pipeline.resolve("validation-report.md"), "previous migration report");
        Path draft = tempDir.resolve("docs/validation-report-draft-check.md");
        var cli = new CommandRunner(new DocPublishValidationCommand());
        for (int i = 0; i < 2; i++) {
            Files.writeString(draft, "one-off check " + i);
            var output = new StringWriter();
            cli.setOut(new PrintWriter(output));
            assertEquals(0, cli.execute("--project", tempDir.toString(), "--input", draft.toString()));
            Path published = tempDir.resolve(output.toString().strip());
            assertEquals(tempDir.resolve("docs"), published.getParent());
            assertEquals("one-off check " + i, Files.readString(published));
            assertFalse(Files.exists(draft));
        }
        try (var paths = Files.list(tempDir.resolve("docs"))) {
            assertEquals(2, paths.filter(Files::isRegularFile).count());
        }
        assertEquals("previous migration report", Files.readString(report));
        assertEquals(original, Files.readString(state));
        Files.writeString(draft, "Execute result");
        assertEquals(1,
                cli.execute("--project", tempDir.toString(), "--input", draft.toString(), "--pipeline", "unknown"));
        assertEquals(0, cli.execute("--project", tempDir.toString(), "--input", draft.toString(), "--pipeline", id));
        assertEquals("Execute result", Files.readString(report));
        assertEquals(original, Files.readString(state));
    }

    @Test
    @Tag("cli-compat")
    void publishValidationAcceptsAbsoluteAndRelativeDraftsThroughAProjectAlias() throws Exception {
        Path project = Files.createDirectory(tempDir.resolve("project"));
        Path docs = Files.createDirectory(project.resolve("docs"));
        Path alias = tempDir.resolve("alias");
        try {
            Files.createSymbolicLink(alias, project);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("Project aliases require symbolic link support: " + e.getMessage());
        }
        var cli = new CommandRunner(new DocPublishValidationCommand());
        Path pipeline = Files.createDirectories(docs.resolve("camel-kit/1000-orders"));
        Path relative = Path.of("docs", "validation-report-draft-orders.md");
        Files.writeString(project.resolve(relative), "pipeline");
        assertEquals(0, cli.execute("--project", alias.toString(), "--input", alias.resolve(relative).toString(),
                "--pipeline", "1000-orders"));
        assertEquals("pipeline", Files.readString(pipeline.resolve("validation-report.md")));
        Files.writeString(project.resolve(relative), "logical working directory");
        assertEquals(0, cli.execute("--project", project.toRealPath().toString(), "--input",
                alias.resolve(relative).toString()));
        Files.writeString(project.resolve(relative), "project");
        assertEquals(0, cli.execute("--project", alias.toString(), "--input", relative.toString()));
    }

    @Test
    void refusesInvalidReportDestinationsAndPreservesDrafts() throws Exception {
        Path docs = Files.createDirectory(tempDir.resolve("docs"));
        Path draft = Files.writeString(docs.resolve("validation-report-draft-orders.md"), "original");
        var cli = new CommandRunner(new DocPublishValidationCommand());
        for (String id : new String[]{"../001-orders", "002-missing"}) {
            assertEquals(1,
                    cli.execute("--project", tempDir.toString(), "--input", draft.toString(), "--pipeline", id));
        }
        var error = new StringWriter();
        cli.setErr(new PrintWriter(error));
        Path missing = docs.resolve("validation-report-draft-missing.md");
        assertEquals(1, cli.execute("--project", tempDir.toString(), "--input", missing.toString()));
        assertTrue(error.toString().contains("Validation path does not exist"), error::toString);
        Path traversal = docs.resolve("../docs").resolve(draft.getFileName());
        assertEquals(1, cli.execute("--project", tempDir.toString(), "--input", traversal.toString()));
        Path link = Files.createSymbolicLink(docs.resolve("validation-report-draft-link.md"), draft);
        assertEquals(1, cli.execute("--project", tempDir.toString(), "--input", link.toString()));
        assertEquals("original", Files.readString(draft));
        assertTrue(Files.isSymbolicLink(link));
        assertFalse(Files.exists(docs.resolve("camel-kit")));
    }

    @Test
    void checkWithFrontmatter() throws Exception {
        String content = FrontmatterHandler.writeFrontmatter(
                StalenessInfo.stale("spec changed", "2026-05-13T10:00:00Z"),
                new GeneratedInfo("2026-05-13T09:00:00Z", "camel-plan", "design-spec.md"),
                "# Plan\n");
        Path file = writeDoc("plan.md", content);

        String json = runCheck(file.toString());
        JsonNode node = MAPPER.readTree(json);

        assertTrue(node.get("stale").asBoolean());
        assertEquals("spec changed", node.get("reason").asText());
        assertEquals("2026-05-13T10:00:00Z", node.get("since").asText());
        assertEquals("camel-plan", node.get("generated").get("by").asText());
        assertEquals("design-spec.md", node.get("generated").get("from").asText());
    }

    @Test
    void checkWithoutFrontmatter() throws Exception {
        Path file = writeDoc("plain.md", "# Just a document\n");

        String json = runCheck(file.toString());
        JsonNode node = MAPPER.readTree(json);

        assertFalse(node.get("stale").asBoolean());
        assertTrue(node.get("since").isNull());
        assertTrue(node.get("reason").isNull());
        assertTrue(node.get("generated").isNull());
    }

    @Test
    void checkNonexistentFileReturnsError() {
        int code = runCheckExpectError(tempDir.resolve("missing.md").toString());
        assertEquals(1, code);
    }

    @Test
    void staleMarksFile() throws Exception {
        String content = FrontmatterHandler.writeFrontmatter(
                StalenessInfo.fresh(),
                new GeneratedInfo("2026-05-13T09:00:00Z", "camel-plan", "design-spec.md"),
                "# Plan\n");
        Path file = writeDoc("plan.md", content);

        int code = runStale("--reason", "spec changed", file.toString());
        assertEquals(0, code);

        String updated = Files.readString(file);
        String yaml = FrontmatterHandler.extractFrontmatterYaml(updated);
        StalenessInfo info = FrontmatterHandler.parseStaleness(yaml);
        assertTrue(info.isStale());
        assertEquals("spec changed", info.getReason());
        assertNotNull(info.getSince());
    }

    @Test
    void staleRequiresReason() {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new DocStaleCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        int code = cl.execute(tempDir.resolve("any.md").toString());
        assertNotEquals(0, code);
    }

    @Test
    void staleRejectsBlankReason() throws Exception {
        Path file = writeDoc("doc.md",
                FrontmatterHandler.writeFrontmatter(StalenessInfo.fresh(), null, "# Doc\n"));
        int code = runStale("--reason", "", file.toString());
        assertEquals(1, code);

        StalenessInfo info = FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(file)));
        assertFalse(info.isStale());
    }

    @Test
    void staleNonexistentFileReturnsError() {
        int code = runStale("--reason", "test", tempDir.resolve("missing.md").toString());
        assertEquals(1, code);
    }

    @Test
    void unstaleClearsFile() throws Exception {
        String content = FrontmatterHandler.writeFrontmatter(
                StalenessInfo.stale("old reason", "2026-05-13T10:00:00Z"),
                new GeneratedInfo("2026-05-13T09:00:00Z", "camel-plan", "design-spec.md"),
                "# Plan\n");
        Path file = writeDoc("plan.md", content);

        int code = runUnstale(file.toString());
        assertEquals(0, code);

        String updated = Files.readString(file);
        String yaml = FrontmatterHandler.extractFrontmatterYaml(updated);
        StalenessInfo info = FrontmatterHandler.parseStaleness(yaml);
        assertFalse(info.isStale());
        assertNull(info.getSince());
        assertNull(info.getReason());
    }

    @Test
    void unstaleNonexistentFileReturnsError() {
        int code = runUnstale(tempDir.resolve("missing.md").toString());
        assertEquals(1, code);
    }

    @Test
    void cascadePropagatesStaleness() throws Exception {
        Path spec = writeDoc("design-spec.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        null,
                        "# Design Spec\n"));

        Path plan = writeDoc("implementation-plan.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T09:00:00Z", "camel-plan", "design-spec.md"),
                        "# Plan\n"));

        Path report = writeDoc("execution-report.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T10:00:00Z", "camel-execute", "implementation-plan.md"),
                        "# Report\n"));

        int code = runStale("--reason", "spec amended", "--cascade", spec.toString());
        assertEquals(0, code);

        StalenessInfo specInfo = FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(spec)));
        assertTrue(specInfo.isStale());

        StalenessInfo planInfo = FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(plan)));
        assertTrue(planInfo.isStale());
        assertTrue(planInfo.getReason().contains("design-spec.md"));

        StalenessInfo reportInfo = FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(report)));
        assertTrue(reportInfo.isStale());
        assertTrue(reportInfo.getReason().contains("implementation-plan.md"));
    }

    @Test
    void cascadeWithNoDownstreamOnlyMarksTarget() throws Exception {
        Path spec = writeDoc("design-spec.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        null,
                        "# Design Spec\n"));

        Path unrelated = writeDoc("readme.md", "# Readme\nNo frontmatter.\n");

        int code = runStale("--reason", "changed", "--cascade", spec.toString());
        assertEquals(0, code);

        StalenessInfo specInfo = FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(spec)));
        assertTrue(specInfo.isStale());

        String unrelatedContent = Files.readString(unrelated);
        assertFalse(FrontmatterHandler.hasFrontmatter(unrelatedContent));
    }

    @Test
    void migrationProvenanceCascadesFromTheFirstDownstreamArtifact() throws Exception {
        Path requirements = writeDoc("business-requirements.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T08:00:00Z", "camel-migrate", null),
                        "# Business Requirements\n"));
        Path analysis = writeDoc("migration-analysis.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T09:00:00Z", "camel-migrate", "business-requirements.md"),
                        "# Migration Analysis\n"));
        Path design = writeDoc("design-spec.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T10:00:00Z", "camel-migrate", "migration-analysis.md"),
                        "# Design Spec\n"));
        Path runbook = writeDoc("migration-runbook.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T11:00:00Z", "camel-migrate", "design-spec.md"),
                        "# Migration Runbook\n"));
        Path plan = writeDoc("implementation-plan.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T12:00:00Z", "camel-plan", "design-spec.md"),
                        "# Plan\n"));
        Path report = writeDoc("execution-report.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T13:00:00Z", "camel-execute", "implementation-plan.md"),
                        "# Report\n"));

        assertEquals(0, runStale("--reason", "business requirements changed", "--cascade", analysis.toString()));

        assertFalse(staleness(requirements).isStale(), "The amended upstream document remains current");
        assertTrue(staleness(analysis).isStale());
        assertTrue(staleness(design).isStale());
        assertTrue(staleness(runbook).isStale());
        assertTrue(staleness(plan).isStale());
        assertTrue(staleness(report).isStale());
    }

    @Test
    void directDesignAmendmentStalesBothChildrenWhileKeepingDesignCurrent() throws Exception {
        Path design = writeDoc("design-spec.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T10:00:00Z", "camel-migrate", "migration-analysis.md"),
                        "# Design Spec\n"));
        Path runbook = writeDoc("migration-runbook.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T11:00:00Z", "camel-migrate", "design-spec.md"),
                        "# Migration Runbook\n"));
        Path plan = writeDoc("implementation-plan.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T12:00:00Z", "camel-plan", "design-spec.md"),
                        "# Plan\n"));
        Path report = writeDoc("execution-report.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T13:00:00Z", "camel-execute", "implementation-plan.md"),
                        "# Report\n"));

        assertEquals(0, runStale("--reason", "design spec changed", "--cascade", runbook.toString()));
        assertFalse(staleness(design).isStale(), "The amended design remains current");
        assertTrue(staleness(runbook).isStale());
        assertFalse(staleness(plan).isStale(), "The implementation branch is independent of the runbook");
        assertFalse(staleness(report).isStale());

        assertEquals(0, runStale("--reason", "design spec changed", "--cascade", plan.toString()));

        assertFalse(staleness(design).isStale(), "The amended design remains current");
        assertTrue(staleness(runbook).isStale());
        assertTrue(staleness(plan).isStale());
        StalenessInfo reportInfo = staleness(report);
        assertTrue(reportInfo.isStale());
        assertTrue(reportInfo.getReason().contains("implementation-plan.md"));
    }

    private static StalenessInfo staleness(Path file) throws Exception {
        return FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(file)));
    }

    private int runInit(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandRunner cl = new CommandRunner(new DocInitCommand());
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        return cl.execute(args);
    }

    @Test
    void initAddsMetadataToPlainDocument() throws Exception {
        Path file = writeDoc("plan.md", "# Implementation Plan\n\nBody content.\n");

        int code = runInit("--by", "camel-plan", "--from", "design-spec.md", file.toString());
        assertEquals(0, code);

        String updated = Files.readString(file);
        assertTrue(FrontmatterHandler.hasFrontmatter(updated));

        String yaml = FrontmatterHandler.extractFrontmatterYaml(updated);
        StalenessInfo info = FrontmatterHandler.parseStaleness(yaml);
        assertFalse(info.isStale());

        GeneratedInfo gen = FrontmatterHandler.parseGenerated(yaml);
        assertNotNull(gen);
        assertEquals("camel-plan", gen.getBy());
        assertEquals("design-spec.md", gen.getFrom());
        assertNotNull(gen.getAt());
    }

    @Test
    void initAllowsRootArtifactWithoutSource() throws Exception {
        Path file = writeDoc("design-spec.md", "# Design Spec\n");

        int code = runInit("--by", "camel-brainstorm", file.toString());
        assertEquals(0, code);

        String yaml = FrontmatterHandler.extractFrontmatterYaml(Files.readString(file));
        GeneratedInfo generated = FrontmatterHandler.parseGenerated(yaml);
        assertNotNull(generated);
        assertEquals("camel-brainstorm", generated.getBy());
        assertNull(generated.getFrom());
        assertFalse(yaml.contains("from:"));
    }

    @Test
    void initIsIdempotent() throws Exception {
        String content = FrontmatterHandler.writeFrontmatter(
                StalenessInfo.stale("old reason", "2026-05-13T10:00:00Z"),
                new GeneratedInfo("2026-05-13T09:00:00Z", "camel-plan", "design-spec.md"),
                "# Plan\n");
        Path file = writeDoc("plan.md", content);

        int code = runInit("--by", "camel-execute", "--from", "other.md", file.toString());
        assertEquals(0, code);

        String updated = Files.readString(file);
        GeneratedInfo gen = FrontmatterHandler.parseGenerated(
                FrontmatterHandler.extractFrontmatterYaml(updated));
        assertEquals("camel-plan", gen.getBy());
        assertEquals("design-spec.md", gen.getFrom());
    }

    @Test
    void initRejectsNonexistentFile() {
        int code = runInit("--by", "test", "--from", "source.md",
                tempDir.resolve("missing.md").toString());
        assertEquals(1, code);
    }

    @Test
    void initPreservesBody() throws Exception {
        Path file = writeDoc("report.md", "# Validation Report\n\nDetailed findings.\n");

        runInit("--by", "camel-validate", "--from", "execution-report.md", file.toString());

        String body = FrontmatterHandler.extractBody(Files.readString(file));
        assertTrue(body.startsWith("# Validation Report"));
        assertTrue(body.contains("Detailed findings."));
    }

    @Test
    void staleWithoutCascadeDoesNotPropagate() throws Exception {
        Path spec = writeDoc("design-spec.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        null,
                        "# Design Spec\n"));

        Path plan = writeDoc("implementation-plan.md",
                FrontmatterHandler.writeFrontmatter(
                        StalenessInfo.fresh(),
                        new GeneratedInfo("2026-05-13T09:00:00Z", "camel-plan", "design-spec.md"),
                        "# Plan\n"));

        int code = runStale("--reason", "spec amended", spec.toString());
        assertEquals(0, code);

        StalenessInfo planInfo = FrontmatterHandler.parseStaleness(
                FrontmatterHandler.extractFrontmatterYaml(Files.readString(plan)));
        assertFalse(planInfo.isStale());
    }
}
