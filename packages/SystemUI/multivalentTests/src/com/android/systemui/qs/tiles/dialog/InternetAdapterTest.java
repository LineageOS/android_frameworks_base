package com.android.systemui.qs.tiles.dialog;

import static android.platform.test.flag.junit.FlagsParameterization.allCombinationsOf;

import static com.android.systemui.qs.tiles.dialog.InternetDetailsContentController.MAX_WIFI_ENTRY_COUNT;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.net.wifi.WifiConfiguration;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.testing.TestableLooper;
import android.testing.TestableResources;
import android.view.View;
import android.widget.LinearLayout;

import androidx.test.filters.SmallTest;

import com.android.systemui.Flags;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.flags.SceneContainerFlagParameterizationKt;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.qs.flags.QsDetailedView;
import com.android.systemui.qs.tiles.dialog.data.repository.TroubleshootingRepository;
import com.android.systemui.qs.tiles.dialog.shared.model.EntryState;
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingState;
import com.android.systemui.qs.tiles.dialog.ui.viewmodel.TroubleshootingViewModel;
import com.android.systemui.res.R;
import com.android.wifitrackerlib.WifiEntry;

import kotlinx.coroutines.flow.MutableStateFlow;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.util.Arrays;
import java.util.List;

@SmallTest
@RunWith(ParameterizedAndroidJunit4.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class InternetAdapterTest extends SysuiTestCase {

    private static final String WIFI_KEY = "Wi-Fi_Key";
    private static final String WIFI_TITLE = "Wi-Fi Title";
    private static final String WIFI_SUMMARY = "Wi-Fi Summary";
    private static final int GEAR_ICON_RES_ID = R.drawable.ic_settings_24dp;
    private static final int LOCK_ICON_RES_ID = R.drawable.ic_friction_lock_closed;
    private static final int SHARED_ICON_RES_ID = R.drawable.ic_group_24dp;

    @Rule
    public MockitoRule mRule = MockitoJUnit.rule();
    @Spy
    private Context mSpyContext = mContext;

    @Mock
    private WifiEntry mInternetWifiEntry;
    @Mock
    private List<WifiEntry> mWifiEntries;
    @Mock
    private WifiEntry mWifiEntry;
    @Mock
    private InternetDetailsContentController mInternetDetailsContentController;
    @Mock
    private Drawable mWifiDrawable;
    @Mock
    private Drawable mGearIcon;
    @Mock
    private Drawable mLockIcon;
    @Mock
    private Drawable mSharedIcon;
    @Mock
    private MutableStateFlow<TroubleshootingState> mTroubleshootingStateFlow;
    @Mock
    private TroubleshootingRepository mTroubleshootingRepository;
    @Mock
    private InternetAdapter.WifiTroubleshootingClickListener mTroubleshootingClickListener;

    private TroubleshootingViewModel mTroubleshootingViewModel;

    private TestableResources mTestableResources;
    private InternetAdapter mInternetAdapter;
    private InternetAdapter.InternetViewHolder mViewHolder;
    private KosmosJavaAdapter mKosmos;

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        List<FlagsParameterization> aconfigCombinations = allCombinationsOf(
                Flags.FLAG_QS_WIFI_CONFIG,
                Flags.FLAG_QS_WIFI_MULTIUSER,
                Flags.FLAG_QS_TILE_DETAILED_VIEW
        );

        return SceneContainerFlagParameterizationKt.andSceneContainer(aconfigCombinations);
    }

    public InternetAdapterTest(FlagsParameterization flags) {
        super();
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() {
        mTestableResources = mContext.getOrCreateTestableResources();
        when(mInternetWifiEntry.getTitle()).thenReturn(WIFI_TITLE);
        when(mInternetWifiEntry.getSummary(false)).thenReturn(WIFI_SUMMARY);
        when(mInternetWifiEntry.isDefaultNetwork()).thenReturn(true);
        when(mInternetWifiEntry.hasInternetAccess()).thenReturn(true);
        when(mWifiEntry.getKey()).thenReturn(WIFI_KEY);
        when(mWifiEntry.getTitle()).thenReturn(WIFI_TITLE);
        when(mWifiEntry.getSummary(false)).thenReturn(WIFI_SUMMARY);

        // Stub mutate() for mock Drawables
        when(mWifiDrawable.mutate()).thenReturn(mWifiDrawable);
        when(mGearIcon.mutate()).thenReturn(mGearIcon);
        when(mLockIcon.mutate()).thenReturn(mLockIcon);
        when(mSharedIcon.mutate()).thenReturn(mSharedIcon);

        mTestableResources.addOverride(GEAR_ICON_RES_ID, mGearIcon);
        mTestableResources.addOverride(LOCK_ICON_RES_ID, mLockIcon);
        mTestableResources.addOverride(SHARED_ICON_RES_ID, mSharedIcon);

        mKosmos = new KosmosJavaAdapter(this);
        mTroubleshootingViewModel = spy(new TroubleshootingViewModel(mTroubleshootingRepository));
        mInternetAdapter = new InternetAdapter(mInternetDetailsContentController,
            mKosmos.getTestScope(), QsDetailedView.isEnabled(),
            mKosmos.getFakeUserRepository(), mTroubleshootingViewModel);
        mViewHolder = mInternetAdapter.onCreateViewHolder(new LinearLayout(mContext), 0);
        mInternetAdapter.setWifiEntries(Arrays.asList(mWifiEntry), 1 /* wifiEntriesCount */);
    }

    @Test
    public void getItemCount_returnWifiEntriesCount() {
        for (int i = 0; i < MAX_WIFI_ENTRY_COUNT; i++) {
            mInternetAdapter.setWifiEntries(mWifiEntries, i /* wifiEntriesCount */);

            assertThat(mInternetAdapter.getItemCount()).isEqualTo(i);
        }
    }

    @Test
    public void onBindViewHolder_bindWithOpenWifiNetwork_verifyView() {
        when(mWifiEntry.getSecurity()).thenReturn(WifiEntry.SECURITY_NONE);
        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiTitleText.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiSummaryText.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiIcon.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void onBindViewHolder_bindWithSecurityWifiNetwork_verifyView() {
        when(mWifiEntry.getSecurity()).thenReturn(WifiEntry.SECURITY_PSK);
        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiTitleText.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiSummaryText.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiIcon.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void onBindViewHolder_getWifiDrawableNull_noCrash() {
        when(mInternetDetailsContentController.getWifiDrawable(any())).thenReturn(null);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiIcon.getDrawable()).isNull();
    }

    @Test
    public void onBindViewHolder_getWifiDrawableNotNull_setWifiIconDrawable() {
        when(mInternetDetailsContentController.getWifiDrawable(any())).thenReturn(mWifiDrawable);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiIcon.getDrawable()).isEqualTo(mWifiDrawable);
    }

    @Test
    public void setWifiEntries_wifiCountLessThenMaxCount_setWifiCount() {
        final int wifiCount = MAX_WIFI_ENTRY_COUNT - 1;
        mInternetAdapter.mMaxEntriesCount = MAX_WIFI_ENTRY_COUNT;

        mInternetAdapter.setWifiEntries(mWifiEntries, wifiCount);

        assertThat(mInternetAdapter.mWifiEntriesCount).isEqualTo(wifiCount);
    }

    @Test
    public void setWifiEntries_wifiCountGreaterThenMaxCount_setMaxCount() {
        final int wifiCount = MAX_WIFI_ENTRY_COUNT;
        mInternetAdapter.mMaxEntriesCount = MAX_WIFI_ENTRY_COUNT - 1;

        mInternetAdapter.setWifiEntries(mWifiEntries, wifiCount);

        assertThat(mInternetAdapter.mWifiEntriesCount).isEqualTo(mInternetAdapter.mMaxEntriesCount);
    }

    @Test
    public void setMaxEntriesCount_maxCountLessThenZero_doNothing() {
        mInternetAdapter.mMaxEntriesCount = MAX_WIFI_ENTRY_COUNT;
        final int maxCount = -1;

        mInternetAdapter.setMaxEntriesCount(maxCount);

        assertThat(mInternetAdapter.mMaxEntriesCount).isEqualTo(MAX_WIFI_ENTRY_COUNT);
    }

    @Test
    public void setMaxEntriesCount_maxCountGreaterThenWifiCount_updateMaxCount() {
        mInternetAdapter.mWifiEntriesCount = MAX_WIFI_ENTRY_COUNT - 2;
        mInternetAdapter.mMaxEntriesCount = MAX_WIFI_ENTRY_COUNT;
        final int maxCount = MAX_WIFI_ENTRY_COUNT - 1;

        mInternetAdapter.setMaxEntriesCount(maxCount);

        assertThat(mInternetAdapter.mWifiEntriesCount).isEqualTo(MAX_WIFI_ENTRY_COUNT - 2);
        assertThat(mInternetAdapter.mMaxEntriesCount).isEqualTo(maxCount);
    }

    @Test
    public void setMaxEntriesCount_maxCountLessThenWifiCount_updateBothCount() {
        mInternetAdapter.mWifiEntriesCount = MAX_WIFI_ENTRY_COUNT;
        mInternetAdapter.mMaxEntriesCount = MAX_WIFI_ENTRY_COUNT;
        final int maxCount = MAX_WIFI_ENTRY_COUNT - 1;

        mInternetAdapter.setMaxEntriesCount(maxCount);

        assertThat(mInternetAdapter.mWifiEntriesCount).isEqualTo(maxCount);
        assertThat(mInternetAdapter.mMaxEntriesCount).isEqualTo(maxCount);
    }

    @Test
    public void viewHolderShouldEnabled_wifiCanConnect_returnTrue() {
        when(mWifiEntry.canConnect()).thenReturn(true);

        assertThat(mViewHolder.shouldEnabled(mWifiEntry)).isTrue();
    }

    @Test
    public void viewHolderShouldEnabled_wifiCanNotConnect_returnFalse() {
        when(mWifiEntry.canConnect()).thenReturn(false);

        assertThat(mViewHolder.shouldEnabled(mWifiEntry)).isFalse();
    }

    @Test
    public void viewHolderShouldEnabled_wifiCanNotConnectButCanDisconnect_returnTrue() {
        when(mWifiEntry.canConnect()).thenReturn(false);
        when(mWifiEntry.canConnect()).thenReturn(true);

        assertThat(mViewHolder.shouldEnabled(mWifiEntry)).isTrue();
    }

    @Test
    public void viewHolderShouldEnabled_wifiCanNotConnectButIsSaved_returnTrue() {
        when(mWifiEntry.canConnect()).thenReturn(false);
        when(mWifiEntry.isSaved()).thenReturn(true);

        assertThat(mViewHolder.shouldEnabled(mWifiEntry)).isTrue();
    }

    @Test
    public void viewHolderOnWifiClick_wifiShouldEditBeforeConnect_startActivity() {
        when(mWifiEntry.shouldEditBeforeConnect()).thenReturn(true);
        mViewHolder = mInternetAdapter.onCreateViewHolder(new LinearLayout(mSpyContext), 0);
        doNothing().when(mSpyContext).startActivity(any());

        mViewHolder.onWifiClick(mWifiEntry, mock(View.class));

        verify(mInternetDetailsContentController).startActivityForDialog(any());
        verify(mSpyContext, never()).startActivity(any());
    }

    @Test
    public void viewHolderOnWifiClick_wifiCanConnect_connectWifi() {
        when(mWifiEntry.canConnect()).thenReturn(true);

        mViewHolder.onWifiClick(mWifiEntry, mock(View.class));

        verify(mInternetDetailsContentController).connect(mWifiEntry);
    }

    @Test
    public void viewHolderOnWifiClick_wifiCanNotConnectButIsSaved_launchWifiDetailsSetting() {
        when(mWifiEntry.canConnect()).thenReturn(false);
        when(mWifiEntry.isSaved()).thenReturn(true);

        mViewHolder.onWifiClick(mWifiEntry, mock(View.class));

        verify(mInternetDetailsContentController).launchWifiDetailsSetting(anyString(), any());
    }

    private InternetAdapter.InternetViewHolder createViewHolder(boolean isInDetailsView) {
        InternetAdapter adapter = new InternetAdapter(
                mInternetDetailsContentController,
                mKosmos.getTestScope(),
                isInDetailsView,
                mKosmos.getFakeUserRepository(),
                mTroubleshootingViewModel);
        return adapter.onCreateViewHolder(new LinearLayout(mContext), 0);
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_WIFI_COMMERCIAL_NETWORKING)
    public void onBind_hasAdminRestrictionsInDetailsView_sets38PercentAlpha() {
        InternetAdapter.InternetViewHolder viewHolder =
                createViewHolder(true /* isInDetailsView */);
        when(mWifiEntry.hasAdminRestrictions()).thenReturn(true);
        when(mInternetDetailsContentController.getWifiDrawable(mWifiEntry))
                .thenReturn(mWifiDrawable);
        when(mWifiEntry.getSecurity()).thenReturn(WifiEntry.SECURITY_PSK);

        viewHolder.onBind(mWifiEntry, false /* hasMultipleFullUsers */);

        assertThat(viewHolder.mWifiIcon.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
        assertThat(viewHolder.mWifiTitleText.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
        assertThat(viewHolder.mWifiSummaryText.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
        assertThat(viewHolder.mFirstWifiEndIcon.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_WIFI_COMMERCIAL_NETWORKING)
    public void onBind_hasAdminRestrictionsNotInDetailsView_sets38PercentAlpha() {
        InternetAdapter.InternetViewHolder viewHolder =
                createViewHolder(false /* isInDetailsView */);
        when(mWifiEntry.hasAdminRestrictions()).thenReturn(true);
        when(mInternetDetailsContentController.getWifiDrawable(mWifiEntry))
                .thenReturn(mWifiDrawable);
        when(mWifiEntry.getSecurity()).thenReturn(WifiEntry.SECURITY_PSK);

        viewHolder.onBind(mWifiEntry, false /* hasMultipleFullUsers */);

        assertThat(viewHolder.mWifiIcon.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
        assertThat(viewHolder.mWifiTitleText.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
        assertThat(viewHolder.mWifiSummaryText.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
        assertThat(viewHolder.mFirstWifiEndIcon.getAlpha())
                .isEqualTo(InternetAdapter.DISABLED_ALPHA);
    }

    @Test
    @EnableFlags(Flags.FLAG_QS_WIFI_COMMERCIAL_NETWORKING)
    public void onBind_normalWifiInDetailsView_setsFullAlpha() {
        InternetAdapter.InternetViewHolder viewHolder =
                createViewHolder(true /* isInDetailsView */);
        when(mWifiEntry.hasAdminRestrictions()).thenReturn(false);
        when(mInternetDetailsContentController.getWifiDrawable(mWifiEntry))
                .thenReturn(mWifiDrawable);
        when(mWifiEntry.getSecurity()).thenReturn(WifiEntry.SECURITY_PSK);

        viewHolder.onBind(mWifiEntry, false /* hasMultipleFullUsers */);

        assertThat(viewHolder.mWifiIcon.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mWifiTitleText.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mWifiSummaryText.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mFirstWifiEndIcon.getAlpha()).isEqualTo(1.0f);
    }

    @Test
    public void onBind_normalWifiNotInDetailsView_setsFullAlpha() {
        InternetAdapter.InternetViewHolder viewHolder =
                createViewHolder(false /* isInDetailsView */);
        when(mWifiEntry.hasAdminRestrictions()).thenReturn(false);
        when(mInternetDetailsContentController.getWifiDrawable(mWifiEntry))
                .thenReturn(mWifiDrawable);

        viewHolder.onBind(mWifiEntry, false /* hasMultipleFullUsers */);

        assertThat(viewHolder.mWifiIcon.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mWifiTitleText.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mWifiSummaryText.getAlpha()).isEqualTo(1.0f);
    }

    @Test
    @DisableFlags(Flags.FLAG_QS_WIFI_COMMERCIAL_NETWORKING)
    public void onBind_flagDisabled_hasAdminRestrictions_setsFullAlpha() {
        InternetAdapter.InternetViewHolder viewHolder =
                createViewHolder(true /* isInDetailsView */);
        when(mWifiEntry.hasAdminRestrictions()).thenReturn(true);
        when(mInternetDetailsContentController.getWifiDrawable(mWifiEntry))
                .thenReturn(mWifiDrawable);

        viewHolder.onBind(mWifiEntry, false /* hasMultipleFullUsers */);

        assertThat(viewHolder.mWifiIcon.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mWifiTitleText.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mWifiSummaryText.getAlpha()).isEqualTo(1.0f);
        assertThat(viewHolder.mFirstWifiEndIcon.getAlpha()).isEqualTo(1.0f);
    }

    @Test
    public void viewHolderUpdateEndIcon_wifiConnected_updateGearIcon() {
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_PSK);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                false /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getDrawable())
                .isEqualTo(mGearIcon);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void viewHolderUpdateEndIcon_wifiConnected_hsu_hideGearIcon() {
        when(mInternetDetailsContentController.isHsuCommercial()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_PSK);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                false /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void onBindViewHolder_canHsuForgetNetwork_showsForgetButton() {
        when(mInternetDetailsContentController.canHsuForgetNetwork(mWifiEntry)).thenReturn(true);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiForgetLayout.getVisibility()).isEqualTo(View.VISIBLE);

        mViewHolder.mWifiForgetButton.performClick();
        verify(mInternetDetailsContentController).forget(mWifiEntry);
    }

    @Test
    public void onBindViewHolder_cannotHsuForgetNetwork_hidesForgetButton() {
        when(mInternetDetailsContentController.canHsuForgetNetwork(mWifiEntry)).thenReturn(false);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiForgetLayout.getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    public void onBindViewHolder_canHsuForgetNetwork_setsOnClickListener() {
        when(mInternetDetailsContentController.canHsuForgetNetwork(mWifiEntry)).thenReturn(true);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);

        assertThat(mViewHolder.mWifiForgetLayout.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiForgetButton.hasOnClickListeners()).isTrue();
    }

    @Test
    public void onBindViewHolder_rebindFromCanForgetToCannotForget_clearsListener() {
        when(mInternetDetailsContentController.canHsuForgetNetwork(mWifiEntry)).thenReturn(true);
        mInternetAdapter.onBindViewHolder(mViewHolder, 0);
        assertThat(mViewHolder.mWifiForgetLayout.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiForgetButton.hasOnClickListeners()).isTrue();

        reset(mInternetDetailsContentController);
        when(mInternetDetailsContentController.canHsuForgetNetwork(mWifiEntry)).thenReturn(false);
        mInternetAdapter.onBindViewHolder(mViewHolder, 0);
        assertThat(mViewHolder.mWifiForgetLayout.getVisibility()).isEqualTo(View.GONE);
        assertThat(mViewHolder.mWifiForgetButton.hasOnClickListeners()).isFalse();
    }

    @Test
    public void viewHolderUpdateEndIcon_wifiDisconnectedAndSecurityPsk_updateLockIcon() {
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_PSK);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                false /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getDrawable())
                .isEqualTo(mLockIcon);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void viewHolderUpdateEndIcon_wifiDisconnectedAndSecurityNone_hideIcon() {
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_NONE);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                false /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    @DisableFlags({Flags.FLAG_QS_WIFI_CONFIG, Flags.FLAG_QS_WIFI_MULTIUSER})
    public void viewHolderUpdateEndIcon_qsWifiConfigFlagDisabled_hideSharedIcon() {
        when(mInternetWifiEntry.isSharedWithOtherUsers()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_NONE);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                true /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    @DisableFlags(Flags.FLAG_QS_TILE_DETAILED_VIEW)
    public void viewHolderUpdateEndIcon_qsTileDetailedViewFlagDisabled_hideSharedIcon() {
        when(mInternetWifiEntry.isSharedWithOtherUsers()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_NONE);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                true /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    @EnableFlags({Flags.FLAG_QS_WIFI_MULTIUSER, Flags.FLAG_QS_TILE_DETAILED_VIEW})
    public void viewHolderUpdateEndIcon_wifiShared_singleUser_hideSharedIcon() {
        when(mInternetWifiEntry.isSharedWithOtherUsers()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_NONE);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                false /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    @EnableFlags({Flags.FLAG_QS_WIFI_MULTIUSER, Flags.FLAG_QS_TILE_DETAILED_VIEW})
    public void viewHolderUpdateEndIcon_wifiConnectedAndShared_hideSharedIcon() {
        when(mInternetWifiEntry.isSharedWithOtherUsers()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_NONE);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                true /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getDrawable())
                .isNotEqualTo(mSharedIcon);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    @EnableFlags({Flags.FLAG_QS_WIFI_MULTIUSER, Flags.FLAG_QS_TILE_DETAILED_VIEW})
    public void viewHolderUpdateEndIcon_wifiDisconnectedAndShared_showSharedIcon() {
        when(mInternetWifiEntry.isSharedWithOtherUsers()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_NONE);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                true /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getDrawable())
                .isEqualTo(mSharedIcon);
        assertThat(mViewHolder.mSecondWifiEndIcon.getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    @EnableFlags({Flags.FLAG_QS_WIFI_MULTIUSER, Flags.FLAG_QS_TILE_DETAILED_VIEW})
    public void viewHolderUpdateEndIcon_wifiSharedAndSecurityPsk_showSharedAndLockIcon() {
        when(mInternetWifiEntry.isSharedWithOtherUsers()).thenReturn(true);
        when(mInternetWifiEntry.getConnectedState()).thenReturn(
                WifiEntry.CONNECTED_STATE_DISCONNECTED);
        when(mInternetWifiEntry.getSecurity()).thenReturn(
                WifiEntry.SECURITY_PSK);

        mViewHolder.updateEndIcons(
                mInternetWifiEntry,
                true /*mHasMultipleFullUsers*/);

        assertThat(mViewHolder.mFirstWifiEndIcon.getDrawable())
                .isEqualTo(mSharedIcon);
        assertThat(mViewHolder.mSecondWifiEndIcon.getDrawable())
                .isEqualTo(mLockIcon);
    }

    @Test
    @DisableFlags({Flags.FLAG_QS_WIFI_CONFIG, Flags.FLAG_QS_WIFI_MULTIUSER})
    public void setShowAllWifi_qsWifiConfigFlagDisabled_returnWifiEntriesCount() {
        int wifiEntryCount = MAX_WIFI_ENTRY_COUNT * 2;
        when(mWifiEntries.size()).thenReturn(wifiEntryCount);
        mInternetAdapter.setShowAllWifi();
        mInternetAdapter.setWifiEntries(mWifiEntries, wifiEntryCount);
        assertThat(mInternetAdapter.getItemCount()).isEqualTo(MAX_WIFI_ENTRY_COUNT);
    }

    @Test
    @DisableFlags(Flags.FLAG_QS_TILE_DETAILED_VIEW)
    public void setShowAllWifi_qsTileDetailedViewFlagDisabled_returnWifiEntriesCount() {
        int wifiEntryCount = MAX_WIFI_ENTRY_COUNT * 2;
        when(mWifiEntries.size()).thenReturn(wifiEntryCount);
        mInternetAdapter.setShowAllWifi();
        mInternetAdapter.setWifiEntries(mWifiEntries, wifiEntryCount);
        assertThat(mInternetAdapter.getItemCount()).isEqualTo(MAX_WIFI_ENTRY_COUNT);
    }

    @Test
    @EnableFlags({Flags.FLAG_QS_WIFI_MULTIUSER, Flags.FLAG_QS_TILE_DETAILED_VIEW})
    public void setShowAllWifi_returnWifiEntriesCount() {
        int wifiEntryCount = MAX_WIFI_ENTRY_COUNT * 2;
        when(mWifiEntries.size()).thenReturn(wifiEntryCount);
        mInternetAdapter.setShowAllWifi();
        mInternetAdapter.setWifiEntries(mWifiEntries, wifiEntryCount);
        assertThat(mInternetAdapter.getItemCount()).isEqualTo(wifiEntryCount);
    }

    @Test
    public void onBindViewHolder_wifiConnectedAndCanSignIn_launchSignIn() {
        when(mWifiEntry.getConnectedState()).thenReturn(WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mWifiEntry.canSignIn()).thenReturn(true);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);
        mViewHolder.mWifiListLayout.performClick();

        verify(mInternetDetailsContentController).launchSignIn(mWifiEntry);
    }

    @Test
    public void onBindViewHolder_wifiConnectedAndCannotSignIn_launchWifiDetailsSetting() {
        when(mWifiEntry.getConnectedState()).thenReturn(WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mWifiEntry.canSignIn()).thenReturn(false);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);
        mViewHolder.mWifiListLayout.performClick();

        verify(mInternetDetailsContentController).launchWifiDetailsSetting(eq(WIFI_KEY),
                any());
    }

    @Test
    public void onBindViewHolder_wifiConnected_hsuCommercial_doesNotLaunchWifiDetailsSetting() {
        when(mInternetDetailsContentController.isHsuCommercial()).thenReturn(true);
        when(mWifiEntry.getConnectedState()).thenReturn(WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mWifiEntry.canSignIn()).thenReturn(false);

        mInternetAdapter.onBindViewHolder(mViewHolder, 0);
        mViewHolder.mWifiListLayout.performClick();

        verify(mInternetDetailsContentController, never())
                .launchWifiDetailsSetting(anyString(), any());
    }

    @Test
    @EnableFlags(com.android.settings.flags.Flags
            .FLAG_RECEIVE_TROUBLESHOOTING_MESSAGE_ON_INTERNET_DIALOG)
    public void onBind_wifiConnectedAndTroubleshootingVisible_showsEntryWithCorrectText() {
        WifiConfiguration mockConfig = new WifiConfiguration();
        mockConfig.networkId = 123;
        String expectedTitle = "Fix Wi-Fi Connection";
        when(mWifiEntry.getConnectedState()).thenReturn(WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mWifiEntry.getWifiConfiguration()).thenReturn(mockConfig);
        when(mWifiEntry.getTitle()).thenReturn(expectedTitle);


        EntryState.Data wifiState = new EntryState.Data(true, expectedTitle);

        mViewHolder.onBind(mWifiEntry, false /* hasMultipleFullUsers */, wifiState,
                mTroubleshootingClickListener);

        assertThat(mViewHolder.mWifiTroubleshootingEntry.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mViewHolder.mWifiTroubleshootingEntry.getText().toString())
                .isEqualTo(expectedTitle);

        mViewHolder.mWifiTroubleshootingEntry.performClick();

        verify(mTroubleshootingClickListener).onTroubleshootingClicked(
                expectedTitle, 123, mViewHolder.mWifiTroubleshootingEntry);
    }

    @Test
    @EnableFlags(com.android.settings.flags.Flags
            .FLAG_RECEIVE_TROUBLESHOOTING_MESSAGE_ON_INTERNET_DIALOG)
    public void onBind_wifiDisconnected_hidesTroubleshootingEntry() {
        when(mWifiEntry.getConnectedState()).thenReturn(WifiEntry.CONNECTED_STATE_DISCONNECTED);
        EntryState.Data wifiState = new EntryState.Data(true, "Show Me");
        EntryState.Data mobileState = new EntryState.Data(false, "");
        when(mTroubleshootingViewModel.getUiState()).thenReturn(mTroubleshootingStateFlow);
        when(mTroubleshootingStateFlow.getValue())
                .thenReturn(new TroubleshootingState(wifiState, mobileState));

        mViewHolder.onBind(mWifiEntry, false, wifiState, mTroubleshootingClickListener);

        assertThat(mViewHolder.mWifiTroubleshootingEntry.getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    @EnableFlags(com.android.settings.flags.Flags
            .FLAG_RECEIVE_TROUBLESHOOTING_MESSAGE_ON_INTERNET_DIALOG)
    public void onBind_stateIsHidden_hidesTroubleshootingEntry() {
        when(mWifiEntry.getConnectedState()).thenReturn(WifiEntry.CONNECTED_STATE_CONNECTED);
        when(mWifiEntry.getWifiConfiguration()).thenReturn(new WifiConfiguration());

        EntryState.Data wifiState = new EntryState.Data(false, "hide");
        EntryState.Data mobileState = new EntryState.Data(false, "");
        when(mTroubleshootingViewModel.getUiState()).thenReturn(mTroubleshootingStateFlow);
        when(mTroubleshootingStateFlow.getValue())
                .thenReturn(new TroubleshootingState(wifiState, mobileState));

        mViewHolder.onBind(mWifiEntry, false, wifiState, mTroubleshootingClickListener);

        assertThat(mViewHolder.mWifiTroubleshootingEntry.getVisibility()).isEqualTo(View.GONE);
    }
}
