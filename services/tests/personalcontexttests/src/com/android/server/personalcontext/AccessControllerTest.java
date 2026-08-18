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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.privatecompute.PccSandboxManager;
import android.app.role.RoleManager;
import android.companion.AssociationRequest;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.util.ArrayMap;
import android.util.ArraySet;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.R;
import com.android.server.SystemConfig;
import com.android.server.privatecompute.PccSandboxManagerInternal;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tests covering the functionality of {@link AccessController}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AccessControllerTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testHintPublishingAllowList() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedHintPublishers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST)).isFalse();
    }

    @Test
    public void testInsightPublishingAllowList() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedInsightPublishers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST)).isFalse();
    }

    @Test
    public void testHintReceivingAllowList() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedHintReceivers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST)).isFalse();
    }

    @Test
    public void testInsightReceivingAllowList() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedInsightReceivers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST)).isFalse();
    }

    @Test
    public void testInsightFilteringAllowList() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedInsightFilterers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_FILTER_INSIGHTS_ALLOWLIST)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_FILTER_INSIGHTS_ALLOWLIST)).isFalse();
    }

    @Test
    public void testHintPublishingPermission() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setPermittedHintPublishers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_PUBLISH_HINTS_PERMISSION)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_PUBLISH_HINTS_PERMISSION)).isFalse();
    }

    @Test
    public void testInsightPublishingPermission() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setPermittedInsightPublishers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION)).isFalse();
    }

    @Test
    public void testHintReceivingPermission() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setPermittedHintReceivers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_RECEIVE_HINTS_PERMISSION)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_RECEIVE_HINTS_PERMISSION)).isFalse();
    }

    @Test
    public void testInsightReceivingPermission() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setPermittedInsightReceivers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(
                allowedPackage, AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION)).isTrue();

        assertThat(controller.isPackageAllowed(
                deniedPackage, AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION)).isFalse();
    }

    @Test
    public void testsRegisterVisualizerPackage() {
        final String allowedPackage = "com.foo.baz";
        final String deniedPackage = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedVisualizerRegistrars(Set.of(allowedPackage))
                .build();

        assertThat(
                        controller.isPackageAllowed(
                                allowedPackage,
                                AccessController.ACCESS_REGISTER_VISUALIZER_ALLOWLIST))
                .isTrue();

        assertThat(
                        controller.isPackageAllowed(
                                deniedPackage,
                                AccessController.ACCESS_REGISTER_VISUALIZER_ALLOWLIST))
                .isFalse();
    }

    @Test
    public void testMultipleAllowedPackage() {
        final String allowedPackage = "com.foo.baz";

        final AccessController controller = new AccessControllerBuilder()
                .setAllowedHintReceivers(Set.of(allowedPackage))
                .setAllowedInsightPublishers(Set.of(allowedPackage))
                .build();

        assertThat(controller.isPackageAllowed(allowedPackage,
                AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST
                        | AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST))
                .isTrue();

        assertThat(controller.isPackageAllowed(allowedPackage,
                AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST
                        | AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST
                        | AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST))
                .isFalse();
    }

    @Test
    public void testServiceBindContextPermissionEnforced() {
        final ServiceInfo allowedService = serviceInfo(
                "com.foo.baz", "good_service", Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);
        final ServiceInfo deniedService = serviceInfo("com.foo.bar", "bad_service", null);

        final AccessController controller = new AccessControllerBuilder().build();

        assertThat(controller.isServiceAllowed(allowedService,
                AccessController.ACCESS_BIND_CONTEXT_PERMISSION)).isTrue();

        assertThat(controller.isServiceAllowed(deniedService,
                AccessController.ACCESS_BIND_CONTEXT_PERMISSION)).isFalse();

        assertThrows(IllegalStateException.class, () ->
                controller.isPackageAllowed(
                        "any.package",
                        AccessController.ACCESS_BIND_CONTEXT_PERMISSION));
    }

    @Test
    public void testServiceBindSurfaceVisualizerPermissionEnforced() {
        final ServiceInfo allowedService = serviceInfo(
                "com.foo.baz",
                "good_service",
                Manifest.permission.BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE);
        final ServiceInfo deniedService = serviceInfo("com.foo.bar", "bad_service", null);

        final AccessController controller = new AccessControllerBuilder().build();

        assertThat(controller.isServiceAllowed(allowedService,
                AccessController.ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE)).isTrue();

        assertThat(controller.isServiceAllowed(deniedService,
                AccessController.ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE)).isFalse();

        assertThrows(IllegalStateException.class, () ->
                controller.isPackageAllowed(
                    "any.package",
                    AccessController.ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE));
    }

    @Test
    public void testMultipleServiceFlags() {
        // Service has PCC flag but does not declare BIND_CONTEXT_COMPONENT_SERVICE permission
        final ServiceInfo pccServiceWithoutBindContext =
                serviceInfo("com.foo.baz", "bad_service", null);
        pccServiceWithoutBindContext.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;

        // Service declares BIND_CONTEXT_COMPONENT_SERVICE permission but lacks PCC flag
        final ServiceInfo bindContextServiceWithoutPcc = serviceInfo(
                "com.foo.bar", "bad_service", Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);

        // Service has both
        final ServiceInfo validService =
                serviceInfo(
                        "com.foo.valid",
                        "valid_service",
                        Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);
        validService.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;

        final AccessController controller = new AccessControllerBuilder()
                .setStrictPccCheckEnabled(true)
                .build();

        int multipleFlags = AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION;

        // Verifies that both flags are checked independently.
        assertThat(
                controller.isServiceAllowed(pccServiceWithoutBindContext, multipleFlags)).isFalse();
        assertThat(
                controller.isServiceAllowed(bindContextServiceWithoutPcc, multipleFlags)).isFalse();
        assertThat(controller.isServiceAllowed(validService, multipleFlags)).isTrue();
    }

    @Test
    public void testPccOrTrustedCheck_strictCheckEnabled() {
        final ServiceInfo pccService = serviceInfo("com.foo.baz", "good_service", null);
        pccService.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;
        final ServiceInfo nonPccService = serviceInfo("com.foo.bar", "bad_service", null);

        // This service has restricted access but should not be allowed as the strict check is
        // enabled.
        final String accessRestrictedPackage = "com.access.restricted";
        final ServiceInfo accessRestrictedService =
                serviceInfo(accessRestrictedPackage, "bad_service_2", null);

        // Trusted components are always allowed.
        final ServiceInfo trustedService = serviceInfo("com.trusted", "good_service_2", null);

        final AccessController controller =
                new AccessControllerBuilder()
                        .setStrictPccCheckEnabled(true)
                        .setHasAllowedAssociationsPackages(List.of(accessRestrictedPackage))
                        .addTrustedService(trustedService)
                        .build();

        assertThat(
                        controller.isServiceAllowed(
                                pccService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
        assertThat(
                        controller.isServiceAllowed(
                                nonPccService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isFalse();

        assertThat(
                        controller.isServiceAllowed(
                                accessRestrictedService,
                                AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isFalse();

        assertThat(
                controller.isServiceAllowed(
                        trustedService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
    }

    @Test
    public void testPccOrTrustedCheck_pccAllowedPackage() {
        final ServiceInfo pccAllowedService = serviceInfo("com.pcc.allowed", "service", null);
        final ServiceInfo nonPccService = serviceInfo("com.foo.bar", "service", null);

        final AccessController controller =
                new AccessControllerBuilder()
                        .setStrictPccCheckEnabled(true)
                        .addPccAllowedPackage("com.pcc.allowed")
                        .build();

        assertThat(
                        controller.isServiceAllowed(
                                pccAllowedService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
        assertThat(
                        controller.isServiceAllowed(
                                nonPccService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isFalse();
    }

    @Test
    public void testPccOrTrustedCheck_strictCheckDisabled() {
        final ServiceInfo pccService = serviceInfo("com.foo.baz", "good_service", null);
        pccService.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;
        final ServiceInfo nonPccService = serviceInfo("com.foo.bar", "bad_service", null);

        // Restricted access is allowed if strict check is disabled
        final String accessRestrictedPackage = "com.access.restricted";
        final ServiceInfo accessRestrictedService =
                serviceInfo(accessRestrictedPackage, "bad_service_2", null);

        // Having internet permission cancels out restricted access status.
        final String notAccessRestrictedPackage = "com.access.restricted2";
        final ServiceInfo notAccessRestrictedService =
                serviceInfo(notAccessRestrictedPackage, "bad_service_2", null);

        // Trusted components are always allowed.
        final ServiceInfo trustedService = serviceInfo("com.trusted", "good_service_2", null);

        final AccessController controller =
                new AccessControllerBuilder()
                        .setStrictPccCheckEnabled(false)
                        .setHasAllowedAssociationsPackages(
                                List.of(accessRestrictedPackage, notAccessRestrictedPackage))
                        .allowPermission(
                                Set.of(notAccessRestrictedPackage), Manifest.permission.INTERNET)
                        .addTrustedService(trustedService)
                        .build();

        assertThat(
                        controller.isServiceAllowed(
                                pccService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
        assertThat(
                        controller.isServiceAllowed(
                                nonPccService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isFalse();

        assertThat(
                        controller.isServiceAllowed(
                                accessRestrictedService,
                                AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
        assertThat(
                        controller.isServiceAllowed(
                                notAccessRestrictedService,
                                AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isFalse();

        assertThat(
                        controller.isServiceAllowed(
                                trustedService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
    }

    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ROLE_ACCESS_CONTROL)
    @Test
    public void testPccOrAutoRoleCheck() {
        final ServiceInfo pccService = serviceInfo("com.foo.baz", "good_service", null);
        pccService.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;
        final ServiceInfo nonPccService = serviceInfo("com.foo.bar", "bad_service", null);

        final String autoRolePackageName = "com.access.restricted";
        final ServiceInfo autoRoleService =
                serviceInfo(autoRolePackageName, "bad_service_2", null);

        // Trusted components are always allowed.
        final ServiceInfo trustedService = serviceInfo("com.trusted", "good_service_2", null);

        final AccessController controller =
                new AccessControllerBuilder()
                        .setStrictPccCheckEnabled(true)
                        .setRoleHolders(
                                List.of(autoRolePackageName),
                                AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION)
                        .addTrustedService(trustedService)
                        .build();

        assertThat(
                        controller.isServiceAllowed(
                                pccService, AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                .isTrue();
        assertThat(
                        controller.isServiceAllowed(
                                nonPccService, AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                .isFalse();

        assertThat(
                        controller.isServiceAllowed(
                                autoRoleService,
                                AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                .isTrue();

        assertThat(
                        controller.isServiceAllowed(
                                trustedService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
    }

    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ROLE_ACCESS_CONTROL)
    @Test
    public void testPccOrAutoRoleCheck_roleFlagDisabled() {
        final ServiceInfo pccService = serviceInfo("com.foo.baz", "good_service", null);
        pccService.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;
        final ServiceInfo nonPccService = serviceInfo("com.foo.bar", "bad_service", null);

        final String autoRolePackageName = "com.access.restricted";
        final ServiceInfo autoRoleService =
                serviceInfo(autoRolePackageName, "bad_service_2", null);

        // Trusted components are always allowed.
        final ServiceInfo trustedService = serviceInfo("com.trusted", "good_service_2", null);

        final AccessController controller =
                new AccessControllerBuilder()
                        .setStrictPccCheckEnabled(true)
                        .setRoleHolders(
                                List.of(autoRolePackageName),
                                AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION)
                        .addTrustedService(trustedService)
                        .build();

        assertThat(
                        controller.isServiceAllowed(
                                pccService, AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                .isTrue();
        assertThat(
                        controller.isServiceAllowed(
                                nonPccService, AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                .isFalse();

        assertThat(
                        controller.isServiceAllowed(
                                autoRoleService,
                                AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                .isFalse();

        assertThat(
                        controller.isServiceAllowed(
                                trustedService, AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE))
                .isTrue();
    }

    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ROLE_ACCESS_CONTROL)
    @Test
    public void testActiveAssistantRoleCheck() {
        final String assistantPackageName = "com.google.android.assistant";
        final String nonAssistantPackageName = "com.foo.bar";

        final AccessController controller =
                new AccessControllerBuilder()
                        .setRoleHolders(
                                List.of(assistantPackageName),
                                RoleManager.ROLE_ASSISTANT)
                        .build();

        assertThat(
                        controller.isPackageAllowed(
                                assistantPackageName,
                                AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE))
                .isTrue();

        assertThat(
                        controller.isPackageAllowed(
                                nonAssistantPackageName,
                                AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE))
                .isFalse();
    }

    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ROLE_ACCESS_CONTROL)
    @Test
    public void testActiveAssistantRoleCheck_roleFlagDisabled() {
        final String assistantPackageName = "com.google.android.assistant";

        final AccessController controller =
                new AccessControllerBuilder()
                        .setRoleHolders(
                                List.of(assistantPackageName),
                                RoleManager.ROLE_ASSISTANT)
                        .build();

        assertThat(
                        controller.isPackageAllowed(
                                assistantPackageName,
                                AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE))
                .isFalse();
    }

    @Test
    public void testSystemPackageCheck() {
        final String systemPackageName = "com.google.android.systemapp";
        final String nonSystemPackageName = "com.foo.bar";

        final AccessController controller = new AccessControllerBuilder()
                .setSystemPackage(systemPackageName, /* isSystem= */ true)
                .setSystemPackage(nonSystemPackageName, /* isSystem= */ false)
                .build();

        // Android system package ("android") should be allowed
        assertThat(
                        controller.isPackageAllowed(
                                PersonalContextManagerService.SYSTEM_PACKAGE,
                                AccessController.ACCESS_SYSTEM_PACKAGE))
                .isTrue();

        // Other system app should be allowed
        assertThat(
                        controller.isPackageAllowed(
                                systemPackageName,
                                AccessController.ACCESS_SYSTEM_PACKAGE))
                .isTrue();

        // Non-system package should be denied
        assertThat(
                        controller.isPackageAllowed(
                                nonSystemPackageName,
                                AccessController.ACCESS_SYSTEM_PACKAGE))
                .isFalse();

        // Package that is not installed (NameNotFoundException) should be denied
        assertThat(
                        controller.isPackageAllowed(
                                "com.not.installed",
                                AccessController.ACCESS_SYSTEM_PACKAGE))
                .isFalse();
    }

    @Test
    public void testPccChecksRequireService() {
        final AccessController controller = new AccessControllerBuilder().build();

        assertThrows(IllegalStateException.class, () -> {
            controller.isPackageAllowed(
                    "any.package", AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE);
        });

        assertThrows(IllegalStateException.class, () -> {
            controller.isPackageAllowed(
                    "any.package", AccessController.ACCESS_PCC_OR_AUTO_COMPANION_ROLE);
        });
    }

    @Test
    public void testIsPackageAllowed_SystemPackage() {
        final AccessController controller = new AccessControllerBuilder().build();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_FILTER_INSIGHTS_ALLOWLIST)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_REGISTER_VISUALIZER_ALLOWLIST)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_PUBLISH_HINTS_PERMISSION)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_RECEIVE_HINTS_PERMISSION)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION)).isTrue();
        assertThat(controller.isPackageAllowed(
            PersonalContextManagerService.SYSTEM_PACKAGE,
            AccessController.ACCESS_BIND_CONTEXT_PERMISSION)).isTrue();
    }

    private static ServiceInfo serviceInfo(
            String packageName,
            String name,
            String permission

    ) {
        ApplicationInfo applicationInfo = new ApplicationInfo();
        applicationInfo.packageName = packageName;
        applicationInfo.enabled = true;

        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.applicationInfo = applicationInfo;
        serviceInfo.packageName = packageName;
        serviceInfo.name = name;
        if (permission != null) {
            serviceInfo.permission = permission;
        }
        serviceInfo.enabled = true;

        return serviceInfo;
    }

    @Test
    public void testEnforcePermissions() {
        checkPermission(AccessController.ACCESS_PUBLISH_HINTS_PERMISSION,
                Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        checkPermission(AccessController.ACCESS_RECEIVE_HINTS_PERMISSION,
                Manifest.permission.PERSONAL_CONTEXT_RECEIVE_HINTS);
        checkPermission(AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION,
                Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS);
        checkPermission(AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION,
                Manifest.permission.PERSONAL_CONTEXT_RECEIVE_INSIGHTS);
        checkPermission(AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION,
                Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE);
    }

    @Test
    public void testBypassAllowlistCheckForSystemPackage() {
        final AccessController controller = new AccessControllerBuilder()
                .build();
        assertThat(controller.isPackageAllowed("not.android",
                AccessController.ACCESS_FILTER_INSIGHTS_ALLOWLIST)).isFalse();
        assertThat(controller.isPackageAllowed(
                "android",
                AccessController.ACCESS_FILTER_INSIGHTS_ALLOWLIST)).isTrue();
    }

    @Test
    public void testBypassPermissionsCheckForSystemUid() {
        final AccessController controller = new AccessControllerBuilder()
                .revokePermission(Manifest.permission.PERSONAL_CONTEXT_RECEIVE_HINTS)
                .build();

        assertThrows(SecurityException.class, () -> controller.enforcePermissions(0, 12345,
                AccessController.ACCESS_RECEIVE_HINTS_PERMISSION));
        try {
            controller.enforcePermissions(0, Process.SYSTEM_UID,
                    AccessController.ACCESS_RECEIVE_HINTS_PERMISSION);
        } catch (Throwable e) {
            fail("Should not have thrown " + e);
        }
    }

    @Test
    public void testGetUnderstanderAccessFlags() {
        final int agentFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        assertThat(agentFlags).isEqualTo(
                AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                        | AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE);

        final int oemFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_OEM);
        assertThat(oemFlags).isEqualTo(
                AccessController.ACCESS_PCC_OR_TRUSTED_PACKAGE
                        | AccessController.ACCESS_SYSTEM_PACKAGE);
    }

    private void checkPermission(@AccessController.Access int access, String permission) {
        {
            final AccessController controller = new AccessControllerBuilder()
                    .revokePermission(permission)
                    .build();
            assertThrows(SecurityException.class, () -> {
                controller.enforcePermissions(0, 0, access);
            });
        }

        {
            final AccessController controller = new AccessControllerBuilder()
                    .build();
            try {
                controller.enforcePermissions(0, 0, access);
            } catch (Throwable e) {
                fail("should not have thrown");
            }
        }
    }

    private static class AccessControllerBuilder {
        private final Resources mResources = mock(Resources.class);
        private final PackageManager mPackageManager = mock(PackageManager.class);
        private final PermissionManager mPermissionManager = mock(PermissionManager.class);
        private final RoleManager mRoleManager = mock(RoleManager.class);
        private final PccSandboxManager mPccSandboxManager = mock(PccSandboxManager.class);
        private final SystemConfig mSystemConfig = mock(SystemConfig.class);

        private final PermissionEnforcer mPermissionEnforcer = mock(PermissionEnforcer.class);

        private final HashSet<String> mRevokedPermissions = new HashSet<>();

        AccessControllerBuilder() {
            try {
                when(mPackageManager.getApplicationInfoAsUser(any(), anyInt(), anyInt()))
                        .thenThrow(new PackageManager.NameNotFoundException());
            } catch (PackageManager.NameNotFoundException e) {
                // Ignore.
            }

            when(mPermissionManager.checkPackageNamePermission(any(), any(), anyInt(), anyInt()))
                    .thenReturn(PackageManager.PERMISSION_DENIED);

            setAllowedHintPublishers(Collections.emptySet());
            setAllowedHintReceivers(Collections.emptySet());
            setAllowedInsightPublishers(Collections.emptySet());
            setAllowedInsightReceivers(Collections.emptySet());
            setAllowedVisualizerRegistrars(Collections.emptySet());
        }

        private void setStringsToResource(Set<String> strings, int resourceId) {
            final String[] stringArray = new String[strings.size()];
            strings.toArray(stringArray);
            when(mResources.getStringArray(eq(resourceId))).thenReturn(stringArray);
        }

        private AccessControllerBuilder allowPermission(
                Set<String> packageNames, String permission) {
            for (String packageName : packageNames) {
                doReturn(PackageManager.PERMISSION_GRANTED)
                        .when(mPermissionManager)
                        .checkPackageNamePermission(
                                eq(permission), eq(packageName), anyInt(), anyInt());
            }
            return this;
        }

        public AccessControllerBuilder setStrictPccCheckEnabled(boolean enabled) {
            when(mResources.getBoolean(R.bool.config_enableStrictPersonalContextPccNextCheck))
                    .thenReturn(enabled);
            return this;
        }

        public AccessControllerBuilder revokePermission(String permission) {
            mRevokedPermissions.add(permission);
            return this;
        }

        public AccessControllerBuilder setAllowedHintPublishers(Set<String> publishers) {
            setStringsToResource(publishers,
                    R.array.config_allowlistPersonalContextHintPublishing);

            return this;
        }

        public AccessControllerBuilder setAllowedHintReceivers(Set<String> receivers) {
            setStringsToResource(receivers,
                    R.array.config_allowlistPersonalContextHintReceiving);

            return this;
        }

        public AccessControllerBuilder setAllowedInsightPublishers(Set<String> publishers) {
            setStringsToResource(publishers,
                    R.array.config_allowlistPersonalContextInsightPublishing);

            return this;
        }

        public AccessControllerBuilder setAllowedInsightReceivers(Set<String> receivers) {
            setStringsToResource(receivers,
                    R.array.config_allowlistPersonalContextInsightReceiving);

            return this;
        }

        public AccessControllerBuilder setAllowedVisualizerRegistrars(Set<String> receivers) {
            setStringsToResource(receivers,
                    R.array.config_allowlistPersonalContextVisualizers);

            return this;
        }

        public AccessControllerBuilder setAllowedInsightFilterers(Set<String> receivers) {
            setStringsToResource(receivers,
                    R.array.config_allowlistPersonalContextInsightFiltering);

            return this;
        }

        public AccessControllerBuilder setHasAllowedAssociationsPackages(
                List<String> packageNames) {
            ArrayMap<String, ArraySet<String>> allowedAssociations = new ArrayMap<>();
            for (String packageName : packageNames) {
                // Just need to put anything in the set so it's not empty.
                ArraySet<String> associations = new ArraySet<>();
                associations.add("test association");
                allowedAssociations.put(packageName, associations);
            }
            when(mSystemConfig.getAllowedAssociations()).thenReturn(allowedAssociations);
            return this;
        }

        private final PccSandboxManagerInternal mPccSandboxManagerInternal =
                mock(PccSandboxManagerInternal.class);

        public AccessControllerBuilder addTrustedService(ServiceInfo serviceInfo) {
            when(mPccSandboxManager.isPccTrustedSystemComponent(
                            serviceInfo.getUid(), serviceInfo.packageName))
                    .thenReturn(true);
            return this;
        }

        public AccessControllerBuilder addPccAllowedPackage(String packageName) {
            when(mPccSandboxManagerInternal.isPccAllowedPackage(eq(packageName), anyInt()))
                    .thenReturn(true);
            return this;
        }

        public AccessControllerBuilder setRoleHolders(List<String> packageNames, String role) {
            when(mRoleManager.getRoleHolders(role)).thenReturn(packageNames);
            when(mRoleManager.getRoleHoldersAsUser(eq(role), any())).thenReturn(packageNames);
            return this;
        }

        AccessControllerBuilder setSystemPackage(String packageName, boolean isSystem) {
            ApplicationInfo appInfo = new ApplicationInfo();
            appInfo.packageName = packageName;
            if (isSystem) {
                appInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
            }
            try {
                doReturn(appInfo)
                        .when(mPackageManager)
                        .getApplicationInfoAsUser(eq(packageName), anyInt(), anyInt());
            } catch (PackageManager.NameNotFoundException e) {
                // Ignore
            }
            return this;
        }

        public AccessControllerBuilder setPermittedHintPublishers(Set<String> packageNames) {
            return allowPermission(
                    packageNames, Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        }

        public AccessControllerBuilder setPermittedHintReceivers(Set<String> packageNames) {
            return allowPermission(
                    packageNames, Manifest.permission.PERSONAL_CONTEXT_RECEIVE_HINTS);
        }

        public AccessControllerBuilder setPermittedInsightPublishers(Set<String> packageNames) {
            return allowPermission(
                    packageNames, Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS);
        }

        public AccessControllerBuilder setPermittedInsightReceivers(Set<String> packageNames) {
            return allowPermission(
                    packageNames, Manifest.permission.PERSONAL_CONTEXT_RECEIVE_INSIGHTS);
        }

        public AccessController build() {
            doAnswer(invocation -> {
                for (String permission : (String[]) invocation.getArgument(0)) {
                    if (mRevokedPermissions.contains(permission)) {
                        throw new SecurityException();
                    }
                }
                return null;
            }).when(mPermissionEnforcer).enforcePermissionAllOf(any(), anyInt(), anyInt());
            return new AccessController(
                    new AccessController.Injector() {
                        @Override
                        public Resources getResources() {
                            return mResources;
                        }

                        @Override
                        public PackageManager getPackageManager() {
                            return mPackageManager;
                        }

                        @Override
                        public PermissionEnforcer getPermissionEnforcer() {
                            return mPermissionEnforcer;
                        }

                        @Override
                        public PermissionManager getPermissionManager() {
                            return mPermissionManager;
                        }

                        @Override
                        public RoleManager getRoleManager() {
                            return mRoleManager;
                        }

                        @Override
                        public SystemConfig getSystemConfig() {
                            return mSystemConfig;
                        }

                        @Override
                        public PccSandboxManager getPccSandboxManager() {
                            return mPccSandboxManager;
                        }

                        @Override
                        public PccSandboxManagerInternal getPccSandboxManagerInternal() {
                            return mPccSandboxManagerInternal;
                        }

                        @Override
                        public AccessController.EventListener getEventListener() {
                            return mock(AccessController.EventListener.class);
                        }
                    },
                    mock(UserHandle.class));
        }
    }
}
