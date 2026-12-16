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
import org.aesh.command.parser.OptionParserException;
import org.aesh.parser.ParsedLineIterator;

/** Informational flags act on presence, including an explicit false, without discarding later validation. */
public final class InformationOptionParser extends KitOptionParser {
    @Override
    public void parse(ParsedLineIterator iterator, ProcessedOption option) throws OptionParserException {
        String token = iterator.peekWord();
        if (token.equals("-hV") || token.equals("-Vh")) {
            iterator.pollWord();
            for (char name : token.substring(1).toCharArray()) {
                ProcessedOption flag = option.parent().findOption(String.valueOf(name));
                if (flag == null || !flag.getValues().isEmpty()) {
                    throw new MalformedOptionException("Invalid or repeated option -" + name);
                }
                flag.addValue("true");
            }
        } else {
            super.parse(iterator, option);
            option.getValues().set(0, "true");
        }
    }
}
