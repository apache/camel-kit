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

import org.aesh.command.impl.internal.ProcessedOption;
import org.aesh.command.parser.OptionParser;
import org.aesh.command.parser.OptionParserException;
import org.aesh.parser.ParsedLineIterator;

/** Keeps Kit's scalar strictness and token-based collection arity on both Aesh entry points. */
public class KitOptionParser implements OptionParser {
    @Override
    public void parse(ParsedLineIterator iterator, ProcessedOption option) throws OptionParserException {
        String token = iterator.pollWord();
        if (!option.hasMultipleValues() && !option.getValues().isEmpty()) {
            throw new MalformedOptionException("Option --" + option.name() + " may only be specified once");
        }
        String attached = token.substring(option.isLongNameUsed() ? option.name().length() + 2 : 2);
        if (!option.hasValue()) {
            String value = attached.isEmpty() ? "true" : attached.startsWith("=") ? attached.substring(1) : attached;
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                throw new MalformedOptionException("Option --" + option.name() + " requires true or false");
            }
            option.addValue(value);
            return;
        }
        if (!attached.isEmpty()) {
            option.addValue(attached.startsWith("=") ? attached.substring(1) : attached);
        } else {
            if (!hasValue(iterator, option)) {
                throw new MalformedOptionException("Option --" + option.name() + " requires a value");
            }
            option.addValue(iterator.pollWord());
        }
        if (option.hasMultipleValues() && option.getValueSeparator() == ' ') {
            while (hasValue(iterator, option)) {
                option.addValue(iterator.pollWord());
            }
        }
    }

    private static boolean hasValue(ParsedLineIterator iterator, ProcessedOption option) {
        return iterator.hasNextWord() && !"--".equals(iterator.peekWord())
                && option.parent().searchAllOptions(iterator.peekWord()) == null;
    }

    /** Distinguishes malformed known options from Aesh's unknown/excess token errors. */
    public static final class MalformedOptionException extends OptionParserException {
        public MalformedOptionException(String message) {
            super(message);
        }
    }
}
