/*
 * Copyright (C) 2026 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.smartspace

import android.view.View
import android.view.ViewGroup
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_CUSTOM_VIEW
import com.android.launcher3.R
import com.android.launcher3.WorkspaceLayoutManager.FIRST_SCREEN_ID
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemViewProvider
import com.android.launcher3.views.ActivityContext

class SmartspaceItemInfo() : ItemInfo(), ItemViewProvider {

    constructor(columns: Int) : this() {
        id = R.id.search_container_workspace
        itemType = ITEM_TYPE_CUSTOM_VIEW
        container = CONTAINER_DESKTOP
        screenId = FIRST_SCREEN_ID
        cellX = 0
        cellY = 0
        spanX = columns
        spanY = 1
    }

    override fun getViewId(): Int = R.id.search_container_workspace

    override fun inflateView(ctx: ActivityContext, parent: ViewGroup): View =
        SmartspaceViewContainer(ctx.asContext(), spanX).apply { tag = this@SmartspaceItemInfo }

    override fun makeShallowCopy(): ItemInfo = SmartspaceItemInfo().also { it.copyFrom(this) }
}
