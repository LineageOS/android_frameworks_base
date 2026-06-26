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

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

public class TestConfigReader {

    /**
     * Extracts all "java-flags" options from the given Tradefed config file.
     */
    public static List<String> jvmFlagsFromConfig(File configFile) {
        List<String> flags = new ArrayList<>();
        if (!configFile.exists()) {
            return flags;
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // Disable DTD validation and external entity resolution for security and speed
            factory.setFeature(
                    "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);

            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(configFile);
            doc.getDocumentElement().normalize();

            NodeList optionList = doc.getElementsByTagName("option");
            for (int i = 0; i < optionList.getLength(); i++) {
                Element option = (Element) optionList.item(i);
                if ("java-flags".equals(option.getAttribute("name"))) {
                    String value = option.getAttribute("value");
                    if (value != null && !value.isEmpty()) {
                        flags.add(value);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Warning: Failed to parse config file "
                    + configFile.getAbsolutePath() + ": " + e.getMessage());
        }
        return flags;
    }
}
