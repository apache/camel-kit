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
package org.apache.camel.kit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.kit.command.DoctorCommand;
import org.apache.camel.kit.command.HelpAwareCommand;
import org.apache.camel.kit.command.HookCommand;
import org.apache.camel.kit.command.InformationOptionParser;
import org.apache.camel.kit.command.InitCommand;
import org.apache.camel.kit.command.TargetCommand;
import org.apache.camel.kit.command.doc.DocCommand;
import org.apache.camel.kit.command.graph.GraphCommand;
import org.apache.camel.kit.command.pipeline.NextIdCommand;
import org.apache.camel.kit.command.plan.PlanCommand;
import org.apache.camel.kit.command.ship.ShipCommand;
import org.apache.camel.kit.config.DistributionConfig;
import org.apache.camel.kit.output.JLinePrinter;
import org.apache.camel.kit.output.Printer;
import org.apache.camel.kit.output.SystemPrinter;
import org.apache.camel.kit.util.AnsiColors;
import org.apache.camel.kit.util.LogoRenderer;
import org.apache.camel.kit.util.TemplateUtils;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;

/**
 * Camel-Kit CLI - Design Apache Camel integrations with AI coding assistants.
 */
@CommandDefinition(
                   name = "camel-kit",
                   generateHelp = true,
                   description = "Design Apache Camel integrations with AI coding assistants")
public class CamelKitMain extends HelpAwareCommand {
    private static DistributionConfig DISTRIBUTION = loadDistribution();

    public static String LATEST_CAMEL_LTS_VERSION = DISTRIBUTION.camelMainVersion();
    public static String CAMEL_MCP_VERSION = DISTRIBUTION.camelMcpVersion();
    public static String DEFAULT_CITRUS_VERSION = DISTRIBUTION.citrusVersion();
    public static String KNOWLEDGE_MCP_VERSION = DISTRIBUTION.knowledgeMcpVersion();
    public static String CITRUS_MCP_VERSION = DISTRIBUTION.citrusMcpVersion();
    public static String CAMEL_MCP_REPOS = DISTRIBUTION.camelMcpRepos();
    public static String KNOWLEDGE_MCP_REPOS = DISTRIBUTION.knowledgeMcpRepos();
    public static String CITRUS_MCP_REPOS = DISTRIBUTION.citrusMcpRepos();
    public static String CAMEL_CATALOG_REPOS = DISTRIBUTION.camelCatalogRepos();
    @Option(parser = InformationOptionParser.class, overrideRequired = true,
            name = "version", shortName = 'V', hasValue = false, description = "Print version information and exit")
    boolean versionRequested;

    private Terminal terminal;
    private Printer printer;
    private boolean tuiEnabled = true;
    private org.apache.camel.kit.tui.TaskTracker taskTracker
            = org.apache.camel.kit.tui.TaskTracker.noop();

    public CamelKitMain() {
        if (System.console() == null) {
            this.printer = new SystemPrinter();
            this.tuiEnabled = false;
            return;
        }
        try {
            this.terminal = TerminalBuilder.builder()
                    .system(true)
                    .build();
            this.printer = new JLinePrinter(terminal);
        } catch (Exception e) {
            // Fallback to system printer
            this.printer = new SystemPrinter();
        }
    }

    /** A host owns its terminal; Kit only needs its output adapter. */
    public CamelKitMain(Printer printer) {
        this.printer = printer;
        this.tuiEnabled = false;
    }

    public Printer getOut() {
        return printer;
    }

    public void setOut(Printer printer) {
        this.printer = printer;
    }

    public org.apache.camel.kit.tui.TaskTracker getTaskTracker() {
        return taskTracker;
    }

    public void setTaskTracker(org.apache.camel.kit.tui.TaskTracker tracker) {
        this.taskTracker = tracker;
    }

    /** Disable the TUI split-screen experience (e.g. when running as a JBang plugin). */
    public void disableTui() {
        this.tuiEnabled = false;
    }

    public boolean isTuiEnabled() {
        return tuiEnabled;
    }

    /**
     * Release the JLine terminal so that another framework (e.g. TamboUI) can acquire the terminal device. Safe to call
     * multiple times.
     */
    public void closeTerminal() {
        if (terminal != null) {
            try {
                terminal.close();
            } catch (Exception ignored) {
            }
            terminal = null;
        }
    }

    public Terminal getTerminal() {
        return terminal;
    }

    private static DistributionConfig loadDistribution() {
        Path distFile = Path.of("distribution.properties");
        if (Files.exists(distFile)) {
            return DistributionConfig.loadFromFileWithClasspathBaseline(distFile);
        }
        return DistributionConfig.loadFromClasspathOrDefaults();
    }

    public static DistributionConfig distribution() {
        return DISTRIBUTION;
    }

    /**
     * Reload the distribution config with cascading overrides. Called by InitCommand when -c or -p options are
     * provided.
     */
    public static void reloadDistribution(java.nio.file.Path configFile, java.util.List<String> cliProperties) {
        DISTRIBUTION = DistributionConfig.loadWithOverrides(configFile, cliProperties);
        LATEST_CAMEL_LTS_VERSION = DISTRIBUTION.camelMainVersion();
        CAMEL_MCP_VERSION = DISTRIBUTION.camelMcpVersion();
        DEFAULT_CITRUS_VERSION = DISTRIBUTION.citrusVersion();
        KNOWLEDGE_MCP_VERSION = DISTRIBUTION.knowledgeMcpVersion();
        CITRUS_MCP_VERSION = DISTRIBUTION.citrusMcpVersion();
        CAMEL_MCP_REPOS = DISTRIBUTION.camelMcpRepos();
        KNOWLEDGE_MCP_REPOS = DISTRIBUTION.knowledgeMcpRepos();
        CITRUS_MCP_REPOS = DISTRIBUTION.citrusMcpRepos();
        CAMEL_CATALOG_REPOS = DISTRIBUTION.camelCatalogRepos();
    }

    public static void main(String[] args) {
        run(args);
    }

    public static void run(String... args) {
        run(new CamelKitMain(), args);
    }

    public static void run(CamelKitMain main, String... args) {
        int exitCode;
        try {
            exitCode = commandLine(main, args).execute(args);
        } finally {
            main.closeTerminal();
        }
        System.exit(exitCode);
    }

    public static CommandRunner commandLine(CamelKitMain main, String... args) {
        CommandRunner commandLine = new CommandRunner(main)
                .addSubcommand("init", new InitCommand(main))
                .addSubcommand("target", new TargetCommand())
                .addSubcommand("doctor", new DoctorCommand(main))
                .addSubcommand("doc", new DocCommand())
                .addSubcommand("hook", new HookCommand())
                .addSubcommand("graph", new GraphCommand())
                .addSubcommand("plan", new PlanCommand())
                .addSubcommand("nextId", new NextIdCommand())
                .addSubcommand("ship", new ShipCommand());

        return commandLine.argumentFiles(args.length == 0 || !"ship".equals(args[0]));
    }

    @Override
    public Integer call() throws Exception {
        if (versionRequested) {
            for (String version : new VersionProvider().getVersion()) {
                out.println(version);
            }
            return 0;
        }
        printBanner();
        out.print(invocation.getHelpInfo());
        return 0;
    }

    /**
     * Print the Camel-Kit banner.
     *
     * <p>
     * Tries to render the logo image using a native terminal image protocol (Kitty, iTerm2, Sixel). Falls back to ASCII
     * art + gradient text when the current terminal does not support any native image protocol.
     */
    public void printBanner() {
        int terminalWidth = terminal != null ? terminal.getWidth() : 80;
        int terminalHeight = terminal != null ? terminal.getHeight() : 24;
        boolean interactive = System.console() != null;

        printer.println();

        boolean imageRendered = interactive && LogoRenderer.tryRender(System.out, terminalWidth, terminalHeight);

        if (!imageRendered) {
            // ASCII art fallback
            String[] camelLines;
            String[] bannerLines;
            try {
                camelLines = TemplateUtils.readLines("art/camelLines.txt");
                bannerLines = TemplateUtils.readLines("art/bannerLines.txt");
            } catch (IOException e) {
                camelLines = new String[]{""};
                bannerLines = new String[]{""};
            }
            printCenteredBlock(camelLines, AnsiColors.CAMEL_GRADIENT, interactive);
            printer.println();
            printCenteredBlock(bannerLines, AnsiColors.CAMEL_GRADIENT, interactive);
        }

        printer.println();

        // Tagline — always shown
        String tagline = "Camel-Kit \u2014 Design Apache Camel Integrations with AI";
        int padding = Math.max(0, (terminalWidth - tagline.length()) / 2);
        String pad = " ".repeat(padding);

        AttributedStyle dimStyle = AttributedStyle.DEFAULT.foregroundRgb(0x888888);
        AttributedStyle mainStyle = AttributedStyle.DEFAULT.bold().foregroundRgb(0xF4AF23);

        // "Camel-Kit — " dimmed, rest in amber
        int splitAt = "Camel-Kit \u2014 ".length();
        printer.print(pad);
        printer.print(!interactive
                ? tagline.substring(0, splitAt)
                : new AttributedString(tagline.substring(0, splitAt), dimStyle).toAnsi(terminal));
        printer.println(!interactive
                ? tagline.substring(splitAt)
                : new AttributedString(tagline.substring(splitAt), mainStyle).toAnsi(terminal));
        printer.println();
    }

    /**
     * Prints a block of text centered on the terminal screen. Calculates padding once based on the longest line to
     * preserve the block's shape.
     */
    private void printCenteredBlock(String[] lines, int[] colors, boolean interactive) {
        int terminalWidth = (terminal != null && terminal.getWidth() > 0) ? terminal.getWidth() : 100;

        // Find max width of the block
        int maxBlockWidth = 0;
        for (String line : lines) {
            maxBlockWidth = Math.max(maxBlockWidth, line.length());
        }

        int leftPadding = Math.max(0, (terminalWidth - maxBlockWidth) / 2);
        String paddingStr = " ".repeat(leftPadding);

        for (int i = 0; i < lines.length; i++) {
            int color = colors[i % colors.length];
            AttributedStyle style = AttributedStyle.DEFAULT.foregroundRgb(color);
            printer.print(paddingStr);
            printer.println(!interactive ? lines[i] : new AttributedString(lines[i], style).toAnsi(terminal));
        }
    }
}
