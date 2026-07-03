/*
 * Copyright 2025 The Android Open Source Project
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

package com.android.server.display;


import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.graphics.PointF;
import android.hardware.display.DisplayTopology;
import android.util.AtomicFilePrintWriter;
import android.util.SparseArray;

import androidx.test.filters.SmallTest;

import com.google.common.io.CharSource;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Tests for {@link DisplayTopologyXmlStore}
 */
@SmallTest
@RunWith(TestParameterInjector.class)
public class DisplayTopologyXmlStoreTest {
    private static final String NO_TOPOLOGIES = """
                <?xml version="1.0" encoding="utf-8"?>
                <displayTopologyState version="1"/>
                """;

    private static final String SIMPLE_TOPOLOGY = """
                <?xml version="1.0" encoding="utf-8"?>
                <displayTopologyState version="1">
                    <topology id="uniqueid0|uniqueid1" order="0">
                        <display id="uniqueid0" primary="true">
                            <position>left</position>
                            <offset>0.0</offset>
                            <children>
                                <display id="uniqueid1" primary="false">
                                    <position>top</position>
                                    <offset>-560.0</offset>
                                    <children>
                                    </children>
                                </display>
                            </children>
                        </display>
                    </topology>
                </displayTopologyState>
                """;

    private static final String IMMUTABLE_TOPOLOGY = """
                <?xml version="1.0" encoding="utf-8"?>
                <displayTopologyState version="1">
                    <topology id="uniqueid10|uniqueid11" order="0" immutable="true">
                        <display id="uniqueid10" primary="true">
                            <position>left</position>
                            <offset>0.0</offset>
                            <children>
                                <display id="uniqueid11" primary="false">
                                    <position>top</position>
                                    <offset>-560.0</offset>
                                    <children>
                                    </children>
                                </display>
                            </children>
                        </display>
                    </topology>
                </displayTopologyState>
                """;

    private static final String MULTIPLE_TOPOLOGIES = """
                <?xml version="1.0" encoding="utf-8"?>
                <displayTopologyState version="1">
                    <topology id="uniqueid0|uniqueid1" order="0">
                        <display id="uniqueid0" primary="true">
                            <position>left</position>
                            <offset>0.0</offset>
                            <children>
                                <display id="uniqueid1" primary="false">
                                    <position>top</position>
                                    <offset>-560.0</offset>
                                    <children>
                                    </children>
                                </display>
                            </children>
                        </display>
                    </topology>
                    <topology id="uniqueid0|uniqueid1|uniqueid2|uniqueid3" order="0">
                        <display id="uniqueid1" primary="false">
                            <position>left</position>
                            <offset>0.0</offset>
                            <children>
                                <display id="uniqueid0" primary="false">
                                    <position>top</position>
                                    <offset>-50</offset>
                                    <children>
                                    </children>
                                </display>
                                <display id="uniqueid2" primary="true">
                                    <position>right</position>
                                    <offset>-100</offset>
                                    <children>
                                        <display id="uniqueid3" primary="false">
                                            <position>bottom</position>
                                            <offset>-300</offset>
                                            <children>
                                            </children>
                                        </display>
                                    </children>
                                </display>
                            </children>
                        </display>
                    </topology>
                </displayTopologyState>
                """;

    private static InputStream asInputStream(String value) throws IOException {
        return CharSource.wrap(value).asByteSource(UTF_8).openStream();
    }

    private static SparseArray<String> generateIdToUniqueId() {
        var res = new SparseArray<String>();
        for (int i = 0; i < 200; i++) {
            res.put(i, "uniqueid" + i);
        }
        return res;
    }

    private static Map<String, Integer> generateUniqueIdToId() {
        var res = new HashMap<String, Integer>();
        for (int i = 0; i < 200; i++) {
            res.put("uniqueid" + i, i);
        }
        return res;
    }

    private static DisplayTopology generateTopology(int displayId1, int displayId2) {
        var topology = new DisplayTopology();
        topology.addDisplay(displayId1, 800, 600, 160);
        topology.addDisplay(displayId2, 1920, 1080, 160);
        return topology;
    }

    @Mock
    private DisplayTopologyXmlStore.Injector mInjector;
    @Mock
    private AtomicFilePrintWriter mPrintWriter0;
    @Mock
    private AtomicFilePrintWriter mPrintWriter1;
    @Mock
    private File mFile;

    private DisplayTopology mTopology;

    /** Setup tests. */
    @Before
    public void setup() throws IOException {
        MockitoAnnotations.initMocks(this);
        configureTopologyFile(NO_TOPOLOGIES, mPrintWriter0);

        when(mInjector.getDisplayIdToUniqueIdMapping()).thenReturn(generateIdToUniqueId());
        when(mInjector.getUniqueIdToDisplayIdMapping()).thenReturn(generateUniqueIdToId());

        mTopology = generateTopology(0, 1);
    }

    @Test
    public void testSaveAndRestoreTopology() {
        final float initialOffset = -560f;
        final float newOffset = -300f;

        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ false);
        store.reloadTopologies(mFile);
        assertThat(store.containsTopology(mTopology)).isFalse();

        assertThat(store.saveTopology(mTopology)).isTrue();
        assertThat(mTopology.getRoot().getChildren().getFirst().getOffset())
                .isEqualTo(initialOffset);
        assertThat(mTopology.getRoot().getWidth()).isEqualTo(800f);
        assertThat(mTopology.getRoot().getHeight()).isEqualTo(600f);

        // Change display size
        assertThat(mTopology.updateDisplay(0, 640, 480, 160)).isTrue();
        assertThat(mTopology.getRoot().getWidth()).isEqualTo(640f);
        assertThat(mTopology.getRoot().getHeight()).isEqualTo(480f);

        // Move display#1.
        mTopology.rearrange(Map.of(0, new PointF(0, 0),
                1, new PointF(newOffset, -1080f)));
        assertThat(mTopology.getRoot().getChildren().getFirst().getOffset()).isEqualTo(newOffset);

        // Restore the topology, should apply saved offset, while keeping the current display sizes
        assertThat(store.containsTopology(mTopology)).isTrue();
        mTopology = store.restoreTopology(mTopology);

        // Offset is taken from the persisted topology.
        assertThat(mTopology.getRoot().getChildren().getFirst().getOffset())
                .isEqualTo(initialOffset);

        // Size is taken from the current topology
        assertThat(mTopology.getRoot().getWidth()).isEqualTo(640f);
        assertThat(mTopology.getRoot().getHeight()).isEqualTo(480f);
    }

    @Test
    public void testSaveTopologyInPrintWriter() throws IOException {
        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ false);
        // Not loaded yet
        assertThat(store.saveTopology(mTopology)).isFalse();

        store.reloadTopologies(mFile);

        assertThat(store.saveTopology(mTopology)).isTrue();
        verify(mPrintWriter0).print(eq(SIMPLE_TOPOLOGY));
        verify(mPrintWriter0).markSuccess();
        verify(mPrintWriter0).close();
    }

    @Test
    public void testRestoreTopology() {
        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ false);

        store.reloadTopologies(mFile);
        var restoredTopology = store.restoreTopology(mTopology);

        // Should return null because there was nothing persisted before.
        assertThat(store.containsTopology(mTopology)).isFalse();
        assertThat(restoredTopology).isNull();

        // Persist topology
        assertThat(store.saveTopology(mTopology)).isTrue();

        // Should return new instance (restored), but equal.
        assertThat(store.containsTopology(mTopology)).isTrue();
        var restoredTopologyAfterSave = store.restoreTopology(mTopology);
        assertThat(restoredTopologyAfterSave).isNotSameInstanceAs(mTopology);
        assertThat(restoredTopologyAfterSave).isEqualTo(mTopology);
    }

    @Test
    public void testReloadTopologies() throws IOException {
        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ false);
        // Move display#1.
        mTopology.rearrange(Map.of(0, new PointF(0, 0),
                1, new PointF(-10f, -1080f)));
        assertThat(mTopology.getRoot().getChildren().getFirst().getOffset()).isEqualTo(-10f);

        configureTopologyFile(SIMPLE_TOPOLOGY, mPrintWriter1);
        store.reloadTopologies(mFile);
        // Should return new instance (restored), with new offset.
        assertThat(store.containsTopology(mTopology)).isTrue();
        var restoredTopology = store.restoreTopology(mTopology);
        assertThat(restoredTopology).isNotSameInstanceAs(mTopology);
        assertThat(restoredTopology.getRoot().getChildren().getFirst().getOffset())
                .isEqualTo(-560f);

        configureTopologyFile(NO_TOPOLOGIES, mPrintWriter0);
        store.reloadTopologies(mFile);
        // Should return null because the topology is not found.
        assertThat(store.containsTopology(mTopology)).isFalse();
        assertThat(store.restoreTopology(mTopology)).isNull();
    }

    @Test
    public void testMultipleTopologies() throws IOException {
        configureTopologyFile(MULTIPLE_TOPOLOGIES, mPrintWriter1);
        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ false);
        store.reloadTopologies(mFile);

        var topology4Displays = new DisplayTopology();
        topology4Displays.addDisplay(0, 800, 600, 160);
        topology4Displays.addDisplay(1, 1920, 1080, 160);
        topology4Displays.addDisplay(2, 480, 640, 160);
        topology4Displays.addDisplay(3, 768, 1024, 160);

        assertThat(store.containsTopology(topology4Displays)).isTrue();
        var restored = store.restoreTopology(topology4Displays);
        assertThat(restored).isNotNull();
        assertThat(restored.getPrimaryDisplayId()).isEqualTo(2);
        assertThat(restored.getRoot()).isNotNull();
        assertThat(restored.getRoot().getDisplayId()).isEqualTo(1);
        assertThat(restored.getRoot().getWidth()).isEqualTo(1920f);
        assertThat(restored.getRoot().getHeight()).isEqualTo(1080f);
        assertThat(restored.getRoot().getOffset()).isEqualTo(0);
        assertThat(restored.getRoot().getChildren().size()).isEqualTo(2);
        assertThat(restored.getRoot().getChildren().getFirst().getDisplayId()).isEqualTo(0);
        assertThat(restored.getRoot().getChildren().getFirst().getWidth()).isEqualTo(800f);
        assertThat(restored.getRoot().getChildren().getFirst().getHeight()).isEqualTo(600f);
        assertThat(restored.getRoot().getChildren().getFirst().getOffset()).isEqualTo(-50);
        assertThat(restored.getRoot().getChildren().getFirst().getChildren().size())
                .isEqualTo(0);
        assertThat(restored.getRoot().getChildren().getLast().getDisplayId()).isEqualTo(2);
        assertThat(restored.getRoot().getChildren().getLast().getWidth()).isEqualTo(480f);
        assertThat(restored.getRoot().getChildren().getLast().getHeight()).isEqualTo(640f);
        assertThat(restored.getRoot().getChildren().getLast().getOffset()).isEqualTo(-100);
        assertThat(restored.getRoot().getChildren().getLast().getChildren().size())
                .isEqualTo(1);

        assertThat(restored.getRoot().getChildren().getLast().getChildren().getFirst()
                 .getDisplayId()).isEqualTo(3);
        assertThat(restored.getRoot().getChildren().getLast().getChildren().getFirst()
                 .getWidth()).isEqualTo(768f);
        assertThat(restored.getRoot().getChildren().getLast().getChildren().getFirst()
                 .getHeight()).isEqualTo(1024f);
        assertThat(restored.getRoot().getChildren().getLast().getChildren().getFirst()
                 .getOffset()).isEqualTo(-300);
    }

    @Test
    public void testLimitNumberOfTopologies() {
        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ false);
        store.reloadTopologies(mFile);
        for (int i = 0; i < 110; i++) {
            assertThat(store.saveTopology(generateTopology(i, i + 1))).isTrue();
        }

        var topology1 = generateTopology(110, 111);
        assertThat(store.containsTopology(topology1)).isFalse();
        assertThat(store.restoreTopology(topology1)).isNull();

        var topology2 = generateTopology(109, 110);
        assertThat(store.containsTopology(topology2)).isTrue();
        assertThat(store.restoreTopology(topology2)).isNotNull();

        var topology3 = generateTopology(10, 11);
        assertThat(store.containsTopology(topology3)).isTrue();
        assertThat(store.restoreTopology(topology3)).isNotNull();

        var topology4 = generateTopology(9, 10);
        assertThat(store.containsTopology(topology4)).isFalse();
        assertThat(store.restoreTopology(topology4)).isNull();

        for (int i = 0; i < 100; i++) {
            var topology = generateTopology(i + 10, i + 11);
            assertThat(store.containsTopology(topology)).isTrue();
            assertThat(store.restoreTopology(topology)).isNotNull();
        }
    }

    @Test
    public void testImmutableTopology() throws IOException {
        doReturn(asInputStream(IMMUTABLE_TOPOLOGY)).when(mInjector).getFileInputStream(eq(mFile),
                any());
        var store = new DisplayTopologyXmlStore(mInjector, "test", /* immutable= */ true);
        store.reloadTopologies(mFile);

        var topology = generateTopology(10, 11);
        assertThat(store.containsTopology(topology)).isTrue();
        var restored = store.restoreTopology(topology);
        assertThat(restored).isNotNull();
        assertThat(store.saveTopology(restored)).isFalse();

        var userTopology = generateTopology(0, 1);
        assertThat(store.containsTopology(userTopology)).isFalse();
        assertThat(store.restoreTopology(userTopology)).isNull();
        assertThat(store.saveTopology(userTopology)).isFalse();
    }

    private void configureTopologyFile(String initialFileContent,
            AtomicFilePrintWriter printWriter) throws IOException {
        doReturn(asInputStream(initialFileContent)).when(mInjector).getFileInputStream(eq(mFile),
                any());
        doReturn(printWriter).when(mInjector).getFilePrintWriter(eq(mFile));
    }
}
