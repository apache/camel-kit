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
package org.apache.camel.kit.generator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;

public class QuteTemplateEngine {

    private final Engine engine;

    public QuteTemplateEngine() {
        this.engine = Engine.builder().addDefaults().build();
    }

    public String render(String templatePath, Map<String, Object> data) {
        String content = readFromClasspath(templatePath);
        Template template = engine.parse(content);
        var instance = template.instance();
        data.forEach(instance::data);
        return instance.render();
    }

    public String renderString(String templateContent, Map<String, Object> data) {
        Template template = engine.parse(templateContent);
        var instance = template.instance();
        data.forEach(instance::data);
        return instance.render();
    }

    private String readFromClasspath(String path) {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(path)) {
            if (is == null) {
                throw new RuntimeException("Template not found on classpath: " + path);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read template: " + path, e);
        }
    }
}
