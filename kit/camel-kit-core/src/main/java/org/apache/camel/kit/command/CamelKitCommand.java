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

import org.apache.camel.kit.CamelKitMain;
import org.apache.camel.kit.output.Printer;
import org.apache.camel.kit.util.AnsiColors;

/**
 * Base class for all Camel-Kit commands (following Camel JBang CamelCommand pattern).
 */
public abstract class CamelKitCommand extends HelpAwareCommand {
    protected final CamelKitMain main;

    protected CamelKitCommand(CamelKitMain main) {
        this.main = main;
    }

    protected Printer printer() {
        return main.getOut();
    }

    @Override
    public Integer call() throws Exception {
        return doCall();
    }

    /**
     * Implement command logic in subclasses.
     */
    public abstract Integer doCall() throws Exception;

    // Convenience methods for colored output
    protected String green(String s) {
        return AnsiColors.green(s);
    }

    protected String red(String s) {
        return AnsiColors.red(s);
    }

    protected String yellow(String s) {
        return AnsiColors.yellow(s);
    }

    protected String cyan(String s) {
        return AnsiColors.cyan(s);
    }

    protected String bold(String s) {
        return AnsiColors.bold(s);
    }

    protected String dim(String s) {
        return AnsiColors.dim(s);
    }
}
