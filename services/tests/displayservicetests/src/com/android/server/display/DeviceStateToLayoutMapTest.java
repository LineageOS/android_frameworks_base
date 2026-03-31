/*
 * Copyright (C) 2022 The Android Open Source Project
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


import static com.android.server.display.DeviceStateToLayoutMap.STATE_DEFAULT;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.view.DisplayAddress;

import androidx.test.filters.SmallTest;

import com.android.server.display.layout.DisplayIdProducer;
import com.android.server.display.layout.Layout;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;


@SmallTest
public class DeviceStateToLayoutMapTest {
    private DeviceStateToLayoutMap mDeviceStateToLayoutMap;

    @Mock DisplayIdProducer mDisplayIdProducerMock;

    @Before
    public void setUp() throws IOException {
        MockitoAnnotations.initMocks(this);

        Mockito.when(mDisplayIdProducerMock.getId(false)).thenReturn(1);

        setupDeviceStateToLayoutMap(getContent());
    }

    //////////////////
    // Test Methods //
    //////////////////

    @Test
    public void testInitialState() {
        Layout configLayout = mDeviceStateToLayoutMap.get(0);

        Layout testLayout = new Layout();
        createDefaultDisplay(testLayout, 123456L);
        createNonDefaultDisplay(testLayout, 78910L, /* enabled= */ false, /* group= */ null,
                /* leadDisplayAddress= */ null);
        createNonDefaultDisplay(testLayout, 98765L, /* enabled= */ true, /* group= */ "group1",
                /* leadDisplayAddress= */ null);
        createNonDefaultDisplay(testLayout, 786L, /* enabled= */ false, /* group= */ "group2",
                /* leadDisplayAddress= */ null);
        createNonDefaultDisplay(testLayout, 1092L, /* enabled= */ true, /* group= */ null,
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 78910L, /* port= */ (int) (78910L & 0xFF)));
        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testSwitchedState() {
        Layout configLayout = mDeviceStateToLayoutMap.get(1);

        Layout testLayout = new Layout();
        createDefaultDisplay(testLayout, 78910L);
        createNonDefaultDisplay(testLayout, 123456L, /* enabled= */ false, /* group= */ null,
                /* leadDisplayAddress= */ null);
        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testThermalBrightnessThrottlingMapId() {
        Layout configLayout = mDeviceStateToLayoutMap.get(2);

        assertEquals("concurrent1", configLayout.getAt(0).getThermalBrightnessThrottlingMapId());
        assertEquals("concurrent2", configLayout.getAt(1).getThermalBrightnessThrottlingMapId());
    }

    @Test
    public void testPowerThrottlingMapId() {
        Layout configLayout = mDeviceStateToLayoutMap.get(5);

        assertEquals("concurrent1", configLayout.getAt(0).getPowerThrottlingMapId());
        assertEquals("concurrent2", configLayout.getAt(1).getPowerThrottlingMapId());
    }

    @Test
    public void testRearDisplayLayout() {
        Layout configLayout = mDeviceStateToLayoutMap.get(2);

        assertEquals(Layout.Display.POSITION_FRONT, configLayout.getAt(0).getPosition());
        assertEquals(Layout.Display.POSITION_REAR, configLayout.getAt(1).getPosition());
    }

    @Test
    public void testRefreshRateZoneId() {
        Layout configLayout = mDeviceStateToLayoutMap.get(3);

        assertEquals("test1", configLayout.getAt(0).getRefreshRateZoneId());
        assertNull(configLayout.getAt(1).getRefreshRateZoneId());
    }

    @Test
    public void testThermalRefreshRateThrottlingMapId() {
        Layout configLayout = mDeviceStateToLayoutMap.get(4);

        assertEquals("test2", configLayout.getAt(0).getRefreshRateThermalThrottlingMapId());
        assertNull(configLayout.getAt(1).getRefreshRateThermalThrottlingMapId());
    }

    @Test
    public void testWholeStateConfig() {
        Layout configLayout = mDeviceStateToLayoutMap.get(99);

        Layout testLayout = new Layout();
        testLayout.createDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 345L, /* port= */ (int) (345L & 0xFF)),
                /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                mDisplayIdProducerMock,  Layout.Display.POSITION_FRONT,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ "brightness1",
                /* refreshRateZoneId= */ "zone1",
                /* refreshRateThermalThrottlingMapId= */ "rr1",
                /* powerThrottlingMapId= */ "power1");
        testLayout.createDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 678L, /* port= */(int) (678L & 0xFF)),
                /* isDefault= */ false, /* isEnabled= */ false, /* displayGroupName= */ "group1",
                mDisplayIdProducerMock, Layout.Display.POSITION_REAR,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ "brightness2",
                /* refreshRateZoneId= */ "zone2",
                /* refreshRateThermalThrottlingMapId= */ "rr2",
                /* powerThrottlingMapId= */ "power2");
        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testLeadDisplayAddress() {
        Layout layout = new Layout();
        createNonDefaultDisplay(layout, 111L, /* enabled= */ true, /* group= */ null,
                /* leadDisplayAddress= */ null);
        createNonDefaultDisplay(layout, 222L, /* enabled= */ true, /* group= */ null,
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 111L, /* port= */ (int) (111L & 0xFF)));

        layout.postProcessLocked();

        com.android.server.display.layout.Layout.Display display111 =
                layout.getByAddress(
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 111L, /* port= */ (int) (111L & 0xFF)));
        com.android.server.display.layout.Layout.Display display222 =
                layout.getByAddress(
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 222L, /* port= */ (int) (222L & 0xFF)));
        assertEquals(display111.getLeadDisplayId(), layout.NO_LEAD_DISPLAY);
        assertEquals(display222.getLeadDisplayId(), display111.getLogicalDisplayId());
    }

    @Test
    public void testLeadDisplayAddress_defaultDisplay() {
        Layout layout = new Layout();
        createDefaultDisplay(layout, 123456L);

        layout.postProcessLocked();

        com.android.server.display.layout.Layout.Display display =
                layout.getByAddress(
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 123456L,
                                /* port= */ (int) (123456L & 0xFF)));
        assertEquals(display.getLeadDisplayId(), layout.NO_LEAD_DISPLAY);
    }

    @Test
    public void testLeadDisplayAddress_noLeadDisplay() {
        Layout layout = new Layout();
        createNonDefaultDisplay(layout, 222L, /* enabled= */ true, /* group= */ null,
                /* leadDisplayAddress= */ null);

        layout.postProcessLocked();

        com.android.server.display.layout.Layout.Display display =
                layout.getByAddress(
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 222L, /* port= */ (int) (222L & 0xFF)));
        assertEquals(display.getLeadDisplayId(), layout.NO_LEAD_DISPLAY);
    }

    @Test
    public void testLeadDisplayAddress_selfLeadDisplayForNonDefaultDisplay() {
        Layout layout = new Layout();

        assertThrows("Expected Layout to throw IllegalArgumentException when the display points out"
                + " itself as a lead display",
                IllegalArgumentException.class,
                () -> layout.createDisplayLocked(
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 123L, /* port= */ (int) (123L & 0xFF)),
                        /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                        mDisplayIdProducerMock,  Layout.Display.POSITION_FRONT,
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 123L, /* port= */ (int) (123L & 0xFF)),
                        /* brightnessThrottlingMapId= */ null, /* refreshRateZoneId= */ null,
                        /* refreshRateThermalThrottlingMapId= */ null,
                        /* powerThrottlingMapId= */ null));
    }

    @Test
    public void testLeadDisplayAddress_wrongLeadDisplayForDefaultDisplay() {
        Layout layout = new Layout();

        assertThrows("Expected Layout to throw IllegalArgumentException when the default display "
                + "has a lead display",
                IllegalArgumentException.class,
                () -> layout.createDisplayLocked(
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 123L, /* port= */ (int) (123L & 0xFF)),
                        /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                        mDisplayIdProducerMock,  Layout.Display.POSITION_FRONT,
                        DisplayAddress.fromPhysicalDisplayId(
                                /* physicalDisplayId= */ 987L, /* port= */ (int) (987L & 0xFF)),
                        /* brightnessThrottlingMapId= */ null, /* refreshRateZoneId= */ null,
                        /* refreshRateThermalThrottlingMapId= */ null,
                        /* powerThrottlingMapId= */ null));
    }

    @Test
    public void testLeadDisplayAddress_notExistingLeadDisplayForNonDefaultDisplay() {
        Layout layout = new Layout();
        createNonDefaultDisplay(layout, 222L, /* enabled= */ true, /* group= */ null,
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 111L, /* port= */ (int) (111L & 0xFF)));

        assertThrows("Expected Layout to throw IllegalArgumentException when a lead display doesn't"
                + " exist", IllegalArgumentException.class, () -> layout.postProcessLocked());
    }

    @Test
    public void testLeadDisplayAddress_leadDisplayInDifferentDisplayGroup() {
        Layout layout = new Layout();
        createNonDefaultDisplay(layout, 111, /* enabled= */ true, /* group= */ "group1",
                /* leadDisplayAddress= */ null);
        createNonDefaultDisplay(layout, 222L, /* enabled= */ true, /* group= */ "group2",
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 111L, /* port= */ (int) (111L & 0xFF)));

        assertThrows("Expected Layout to throw IllegalArgumentException when pointing to a lead "
                + "display in the different group",
                IllegalArgumentException.class, () -> layout.postProcessLocked());
    }

    @Test
    public void testLeadDisplayAddress_cyclicLeadDisplay() {
        Layout layout = new Layout();
        createNonDefaultDisplay(layout, 111, /* enabled= */ true, /* group= */ null,
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 222L, /* port= */ (int) (222L & 0xFF)));
        createNonDefaultDisplay(layout, 222L, /* enabled= */ true, /* group= */ null,
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 333L, /* port= */ (int) (333L & 0xFF)));
        createNonDefaultDisplay(layout, 333L, /* enabled= */ true, /* group= */ null,
                DisplayAddress.fromPhysicalDisplayId(
                        /* physicalDisplayId= */ 222L, /* port= */ (int) (222L & 0xFF)));

        assertThrows("Expected Layout to throw IllegalArgumentException when pointing to a lead "
                + "display in the different group",
                IllegalArgumentException.class, () -> layout.postProcessLocked());
    }

    @Test
    public void testPortOrAddressOnlyInLayout_readLayout_stableEdids() throws Exception {
        setupDeviceStateToLayoutMap(getPortOnlyOrAddressOnlyContent());

        Layout configLayout = mDeviceStateToLayoutMap.get(0);

        Layout testLayout = new Layout();
        // this should be created from port only
        testLayout.createDisplayLocked(DisplayAddress.fromPhysicalDisplayId(
                123, 123),
                /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);

        // this should be created from address only
        testLayout.createDisplayLocked(DisplayAddress.fromPhysicalDisplayId(
                78910L, (int) (78910 & 0xFF)),
                /* isDefault= */ false, /* isEnabled= */ false, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);

        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testPortAndAddressInLayout_readLayout_stableEdids() throws Exception {
        setupDeviceStateToLayoutMap(getPortAndAddressContent());
        Layout configLayout = mDeviceStateToLayoutMap.get(0);

        Layout testLayout = new Layout();
        testLayout.createDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(/* physicalDisplayId= */ 456, /* port= */ 123),
                /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
        testLayout.createDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(12, 789),
                /* isDefault= */ false, /* isEnabled= */ false, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testLeadDisplayAddress_portIsCorrect() throws IOException {
        setupDeviceStateToLayoutMap(getPortAndAddressAndLeadContent());
        Layout configLayout = mDeviceStateToLayoutMap.get(0);

        DisplayAddress leadDisplayAddress =
                DisplayAddress.fromPhysicalDisplayId(456, 123);

        Layout testLayout = new Layout();
        testLayout.createDisplayLocked(leadDisplayAddress,
                /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
        testLayout.createDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(/* physicalDisplayId= */ 12, /* port= */ 789),
                /* isDefault= */ false, /* isEnabled= */ false, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                leadDisplayAddress, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testLeadDisplayPort_portIsCorrect() throws IOException {
        setupDeviceStateToLayoutMap(getPortAndLeadPortContent());
        Layout configLayout = mDeviceStateToLayoutMap.get(0);

        // create address as though we only know the port.
        DisplayAddress leadDisplayAddress =
                DisplayAddress.fromPhysicalDisplayId(/* physicalDisplayId= */ 123, /* port= */ 123);

        DisplayAddress followerDisplayAddress =
                DisplayAddress.fromPhysicalDisplayId(/* physicalDisplayId= */ 789, /* port= */ 789);

        Layout testLayout = new Layout();
        testLayout.createDisplayLocked(leadDisplayAddress,
                /* isDefault= */ true, /* isEnabled= */ true, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                /* leadDisplayAddress= */ null, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
        testLayout.createDisplayLocked(
                followerDisplayAddress,
                /* isDefault= */ false, /* isEnabled= */ false, /* displayGroupName= */ null,
                mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                leadDisplayAddress, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
        testLayout.postProcessLocked();

        assertEquals(testLayout, configLayout);
    }

    @Test
    public void testPut() {
        Layout layout = new Layout();
        int identifier = 10;

        mDeviceStateToLayoutMap.put(identifier, layout);

        assertEquals(layout, mDeviceStateToLayoutMap.get(identifier));
    }

    @Test
    public void testRemove() {
        Layout layout = new Layout();
        int identifier = 10;

        mDeviceStateToLayoutMap.put(identifier, layout);
        mDeviceStateToLayoutMap.remove(identifier);

        assertEquals(mDeviceStateToLayoutMap.get(STATE_DEFAULT),
                mDeviceStateToLayoutMap.get(identifier));
    }

    ////////////////////
    // Helper Methods //
    ////////////////////

    private void createDefaultDisplay(Layout layout, long id) {
        layout.createDefaultDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(id, (int) (id & 0xFF)),
                mDisplayIdProducerMock);
    }

    private void createNonDefaultDisplay(Layout layout, long id, boolean enabled, String group,
            DisplayAddress leadDisplayAddress) {
        layout.createDisplayLocked(
                DisplayAddress.fromPhysicalDisplayId(id, (int) (id & 0xFF)), /* isDefault= */ false,
                enabled, group, mDisplayIdProducerMock, Layout.Display.POSITION_UNKNOWN,
                leadDisplayAddress, /* brightnessThrottlingMapId= */ null,
                /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);
    }

    private void setupDeviceStateToLayoutMap(String content)
            throws IOException {
        Path tempFile = Files.createTempFile("device_state_layout_map", ".tmp");
        Files.write(tempFile, content.getBytes(StandardCharsets.UTF_8));
        mDeviceStateToLayoutMap = new DeviceStateToLayoutMap(mDisplayIdProducerMock,
                tempFile.toFile());
    }

    private String getPortOnlyOrAddressOnlyContent() {
        return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                +  "<layouts>\n"
                +    "<layout>\n"
                +      "<state>0</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<port>123</port>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\">\n"
                +        "<address>78910</address>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +  "</layouts>\n";
    }

    private String getPortAndAddressContent() {
        return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                +  "<layouts>\n"
                +    "<layout>\n"
                +      "<state>0</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<port>123</port>\n"
                +        "<address>456</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\">\n"
                +        "<port>789</port>\n"
                +        "<address>012</address>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +  "</layouts>\n";
    }

    private String getPortAndAddressAndLeadContent() {
        return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                +  "<layouts>\n"
                +    "<layout>\n"
                +      "<state>0</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<port>123</port>\n"
                +        "<address>456</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\">\n"
                +        "<port>789</port>\n"
                +        "<address>012</address>\n"
                +        "<leadDisplayAddress>456</leadDisplayAddress>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +  "</layouts>\n";
    }

    private String getPortAndLeadPortContent() {
        return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                +  "<layouts>\n"
                +    "<layout>\n"
                +      "<state>0</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<port>123</port>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\">\n"
                +        "<port>789</port>\n"
                +        "<leadDisplayPort>123</leadDisplayPort>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +  "</layouts>\n";
    }

    private String getContent() {
        return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                +  "<layouts>\n"
                +    "<layout>\n"
                +      "<state>0</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<address>123456</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\">\n"
                +        "<address>78910</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"true\" displayGroup=\"group1\">\n"
                +        "<address>98765</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\" displayGroup=\"group2\">\n"
                +        "<address>786</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"true\">\n"
                +        "<address>1092</address>\n"
                +        "<leadDisplayAddress>78910</leadDisplayAddress>\n"
                +      "</display>\n"
                +    "</layout>\n"

                +    "<layout>\n"
                +      "<state>1</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<address>78910</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"false\">\n"
                +        "<address>123456</address>\n"
                +      "</display>\n"
                +    "</layout>\n"

                +    "<layout>\n"
                +      "<state>2</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<address>345</address>\n"
                +        "<position>front</position>\n"
                +        "<brightnessThrottlingMapId>concurrent1</brightnessThrottlingMapId>\n"
                +      "</display>\n"
                +      "<display enabled=\"true\">\n"
                +        "<address>678</address>\n"
                +        "<position>rear</position>\n"
                +        "<brightnessThrottlingMapId>concurrent2</brightnessThrottlingMapId>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +    "<layout>\n"
                +      "<state>3</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\" "
                +                                               "refreshRateZoneId=\"test1\">\n"
                +        "<address>345</address>\n"
                +      "</display>\n"
                +      "<display enabled=\"true\">\n"
                +        "<address>678</address>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +    "<layout>\n"
                +      "<state>4</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\" >\n"
                +        "<address>345</address>\n"
                +        "<refreshRateThermalThrottlingMapId>"
                +          "test2"
                +        "</refreshRateThermalThrottlingMapId>"
                +      "</display>\n"
                +      "<display enabled=\"true\">\n"
                +        "<address>678</address>\n"
                +      "</display>\n"
                +    "</layout>\n"
                +    "<layout>\n"
                +      "<state>5</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\">\n"
                +        "<address>345</address>\n"
                +        "<position>front</position>\n"
                +        "<powerThrottlingMapId>concurrent1</powerThrottlingMapId>\n"
                +      "</display>\n"
                +      "<display enabled=\"true\">\n"
                +        "<address>678</address>\n"
                +        "<position>rear</position>\n"
                +        "<powerThrottlingMapId>concurrent2</powerThrottlingMapId>\n"
                +      "</display>\n"
                +    "</layout>\n"

                +    "<layout>\n"
                +      "<state>99</state> \n"
                +      "<display enabled=\"true\" defaultDisplay=\"true\" "
                +                                          "refreshRateZoneId=\"zone1\">\n"
                +         "<address>345</address>\n"
                +         "<position>front</position>\n"
                +         "<brightnessThrottlingMapId>brightness1</brightnessThrottlingMapId>\n"
                +         "<refreshRateThermalThrottlingMapId>"
                +           "rr1"
                +         "</refreshRateThermalThrottlingMapId>"
                +         "<powerThrottlingMapId>power1</powerThrottlingMapId>\n"
                +       "</display>\n"
                +       "<display enabled=\"false\" displayGroup=\"group1\" "
                +                                           "refreshRateZoneId=\"zone2\">\n"
                +         "<address>678</address>\n"
                +         "<position>rear</position>\n"
                +         "<brightnessThrottlingMapId>brightness2</brightnessThrottlingMapId>\n"
                +         "<refreshRateThermalThrottlingMapId>"
                +           "rr2"
                +         "</refreshRateThermalThrottlingMapId>"
                +         "<powerThrottlingMapId>power2</powerThrottlingMapId>\n"
                +       "</display>\n"
                +     "</layout>\n"
                +   "</layouts>\n";
    }
}
