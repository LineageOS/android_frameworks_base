/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.platform.test.ravenwood.ravenrunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class CommandLineParserTest {

    @Test
    public void testParseSimpleTarget() throws Exception {
        CommandLineParser parser = new CommandLineParser();
        parser.parse(new String[]{"MyTestModule"});

        assertEquals(1, parser.getTargets().size());
        assertEquals("MyTestModule", parser.getTargets().get(0).mModuleName);
        int expectedDefaultSharding = "1".equals(System.getenv("RAVENRUNNER_TESTING"))
                ? 1 : Math.min(Runtime.getRuntime().availableProcessors(), 20);
        assertEquals(expectedDefaultSharding, parser.getSharding());
        assertTrue(parser.shouldBuild());
        assertTrue(parser.shouldRun());
    }

    @Test
    public void testParseMultipleTargets() throws Exception {
        CommandLineParser parser = new CommandLineParser();
        parser.parse(new String[]{"Test1", "Test2:ClassA", "Test3:ClassB#methodC"});

        assertEquals(3, parser.getTargets().size());
        assertEquals("Test1", parser.getTargets().get(0).mModuleName);

        assertEquals("Test2", parser.getTargets().get(1).mModuleName);
        assertEquals("ClassA", parser.getTargets().get(1).mClassName);

        assertEquals("Test3", parser.getTargets().get(2).mModuleName);
        assertEquals("ClassB", parser.getTargets().get(2).mClassName);
        assertEquals("methodC", parser.getTargets().get(2).mMethodName);
    }

    @Test
    public void testParseSharding() throws Exception {
        CommandLineParser parser = new CommandLineParser();
        parser.parse(new String[]{"--sharding", "8", "Test1"});
        assertEquals(8, parser.getSharding());
    }

    @Test
    public void testParseShardingInvalid() {
        CommandLineParser parser = new CommandLineParser();
        try {
            parser.parse(new String[]{"--sharding", "abc", "Test1"});
            fail("Expected CommandLineParseException");
        } catch (CommandLineParseException e) {
            assertTrue(e.getMessage().contains("Invalid value for --sharding"));
        }
    }

    @Test
    public void testParseShardingNegative() {
        CommandLineParser parser = new CommandLineParser();
        try {
            parser.parse(new String[]{"--sharding", "-5", "Test1"});
            fail("Expected CommandLineParseException");
        } catch (CommandLineParseException e) {
            assertTrue(e.getMessage().contains("Invalid value for --sharding"));
        }
    }

    @Test
    public void testParseFlags() throws Exception {
        CommandLineParser parser = new CommandLineParser();
        parser.parse(new String[]{"--show-log-path", "--progress", "--colors", "Test1"});

        assertTrue(parser.showLogPath());
        assertEquals(CommandLineParser.ColorMode.ALWAYS, parser.getColorMode());
        assertTrue(parser.getProgressEnabled());
    }

    @Test
    public void testParseBuildAndTestFlags() throws Exception {
        CommandLineParser parser = new CommandLineParser();

        // Test only (-t)
        parser.parse(new String[]{"-t", "Test1"});
        assertFalse(parser.shouldBuild());
        assertTrue(parser.shouldRun());

        // Build only (-b)
        parser = new CommandLineParser();
        parser.parse(new String[]{"-b", "Test1"});
        assertTrue(parser.shouldBuild());
        assertFalse(parser.shouldRun());
    }

    @Test
    public void testParseUnknownOption() {
        CommandLineParser parser = new CommandLineParser();
        try {
            parser.parse(new String[]{"--unknown-flag", "Test1"});
            fail("Expected CommandLineParseException");
        } catch (CommandLineParseException e) {
            assertTrue(e.getMessage().contains("Unknown option: --unknown-flag"));
        }
    }

    @Test
    public void testParseNoTargets() {
        CommandLineParser parser = new CommandLineParser();
        try {
            parser.parse(new String[]{"--sharding", "4"});
            fail("Expected CommandLineParseException");
        } catch (CommandLineParseException e) {
            assertTrue(e.getMessage().contains("No test targets specified"));
        }
    }

    @Test
    public void testParseDuplicateTargets() {
        CommandLineParser parser = new CommandLineParser();
        try {
            parser.parse(new String[]{"Test1", "Test2", "Test1:ClassA"});
            fail("Expected CommandLineParseException");
        } catch (CommandLineParseException e) {
            assertTrue(e.getMessage().contains("Duplicate test module: Test1"));
        }
    }
}
