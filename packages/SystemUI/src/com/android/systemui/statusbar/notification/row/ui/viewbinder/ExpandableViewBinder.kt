package com.android.systemui.statusbar.notification.row.ui.viewbinder

import com.android.systemui.statusbar.notification.row.ExpandableView
import com.android.systemui.statusbar.notification.row.ui.viewmodel.ExpandableViewModel as ViewModel

object ExpandableViewBinder {
    @Suppress("RedundantSuspendModifier") // For consistency with how bind normally works.
    suspend fun bind(viewModel: ViewModel, view: ExpandableView) {}
}
