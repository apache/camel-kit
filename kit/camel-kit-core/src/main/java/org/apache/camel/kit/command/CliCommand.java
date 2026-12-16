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

import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.util.concurrent.Callable;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.ParentCommand;

/** Shared execution and output contract for standalone and hosted commands. */
public abstract class CliCommand implements Command<CommandInvocation>, Callable<Integer> {
    protected PrintWriter out = new PrintWriter(System.out, true, Charset.defaultCharset());
    protected PrintWriter err = new PrintWriter(System.err, true, Charset.defaultCharset());
    protected CommandInvocation invocation;
    @ParentCommand
    protected Command<CommandInvocation> parent;

    public void configureOutput(PrintWriter out, PrintWriter err) {
        this.out = out;
        this.err = err;
    }

    protected String commandName() {
        String name = nameOf(this);
        return parent == null ? name : qualifiedName(parent) + " " + name;
    }

    protected static String qualifiedName(Command<?> command) {
        return command instanceof CliCommand cli ? cli.commandName() : nameOf(command);
    }

    private static String nameOf(Object command) {
        for (Class<?> type = command.getClass(); type != null; type = type.getSuperclass()) {
            CommandDefinition definition = type.getAnnotation(CommandDefinition.class);
            if (definition != null) {
                return definition.name();
            }
        }
        throw new IllegalStateException("Missing command definition");
    }

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        this.invocation = invocation;
        try {
            return CommandResult.valueOf(call());
        } catch (UsageException e) {
            err.println(e.getMessage());
            return CommandResult.USAGE_ERROR;
        } catch (Exception e) {
            e.printStackTrace(err);
            return CommandResult.FAILURE;
        } finally {
            out.flush();
            err.flush();
        }
    }

    public static final class UsageException extends IllegalArgumentException {
        public UsageException(String message) {
            super(message);
        }
    }
}
