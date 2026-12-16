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
package org.apache.camel.kit.ship.expression;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShipExpressionPolicyTest {

    @Test
    void acceptsRealSimpleTemplatesAndPredicates() {
        for (String value : new String[]{
                "",
                "plain literal text",
                "città ${body}",
                "${body}",
                "${bodyAs(String)}",
                "${date:now:yyyyMMdd}",
                "${header.CamelFileName}",
                "${exchangeProperty.orderId}-${routeId}",
                "${body} == 'expected'",
                "${bodyAs(String)} =~ 'a.*b'",
                "${header.count}>5",
                "${body} != null && ${header.retries} <= 3 || ${variable.done} == true",
                // Backslash escape sequences are plain text to this gate; any runtime
                // expansion is Camel's, exercised by the sandboxed VALIDATE startup.
                "line\\nfeed",
                // A closing marker without its $init{ opener is inert literal text.
                "orphan }init$ marker"}) {
            assertTrue(ShipExpressionPolicy.isSafeSimple(value), value);
        }
    }

    @Test
    void acceptsTheExactByteBoundAndRejectsOneOver() {
        String bounded = "x".repeat(16_384);

        assertTrue(ShipExpressionPolicy.isSafeSimple(bounded));
        assertFalse(ShipExpressionPolicy.isSafeSimple(bounded + "x"));
        // Multi-byte text is bounded by encoded size, not char count: 8192 two-byte
        // characters fill the budget exactly.
        String twoByte = "è".repeat(8_192);
        assertTrue(ShipExpressionPolicy.isSafeSimple(twoByte));
        assertFalse(ShipExpressionPolicy.isSafeSimple(twoByte + "è"));
    }

    @Test
    void rejectsControlFormatAndMalformedText() {
        for (String value : new String[]{
                null,
                "line\nbreak",
                "nul\u0000byte",
                "del\u007fchar",
                "c1\u0085control",
                "line\u2028separator",
                "para\u2029separator",
                "zero\u200bwidth",
                "bidi\u202eoverride",
                "soft\u00adhyphen",
                "tag\udb40\udc41char",
                "lone\ud800surrogate",
                "lone\udc00low"}) {
            assertFalse(ShipExpressionPolicy.isSafeSimple(value), String.valueOf(value));
        }
    }

    @Test
    void rejectsIndirectExpansion() {
        for (String value : new String[]{
                "$simple{body}",
                "prefix $init{x} suffix",
                "{{app.secret}}",
                "closing }} marker"}) {
            assertFalse(ShipExpressionPolicy.isSafeSimple(value), value);
        }
    }
}
