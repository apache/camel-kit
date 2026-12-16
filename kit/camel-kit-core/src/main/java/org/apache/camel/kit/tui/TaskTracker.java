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
package org.apache.camel.kit.tui;

/**
 * Receives task lifecycle events so the UI can render spinners and ticks.
 */
public interface TaskTracker {

    void startTask(String emoji, String label);

    void finishTask();

    /** No-op implementation used in normal (non-TUI) mode. */
    static TaskTracker noop() {
        return new TaskTracker() {
            @Override
            public void startTask(String emoji, String label) {
            }

            @Override
            public void finishTask() {
            }
        };
    }
}
