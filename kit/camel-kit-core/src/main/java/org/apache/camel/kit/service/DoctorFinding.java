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
package org.apache.camel.kit.service;

import java.util.Objects;

/**
 * Structured diagnostic produced by {@link DoctorService}.
 */
public record DoctorFinding(
        Status status,
        String category,
        String path,
        String message,
        String remediation) {

    public DoctorFinding {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(remediation, "remediation");
    }

    public static DoctorFinding pass(String category, String path, String message, String remediation) {
        return new DoctorFinding(Status.PASS, category, path, message, remediation);
    }

    public static DoctorFinding warn(String category, String path, String message, String remediation) {
        return new DoctorFinding(Status.WARN, category, path, message, remediation);
    }

    public static DoctorFinding fail(String category, String path, String message, String remediation) {
        return new DoctorFinding(Status.FAIL, category, path, message, remediation);
    }

    public enum Status {
        PASS,
        WARN,
        FAIL
    }
}
