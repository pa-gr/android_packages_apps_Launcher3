/*
 * Copyright (C) 2026 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.smartspace

import android.content.Context
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherModel
import com.android.launcher3.LauncherPrefChangeListener
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.LauncherPrefs.Companion.SMARTSPACE_ENABLED
import com.android.launcher3.LauncherPrefs.Companion.SMARTSPACE_PLACED
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.WorkspaceLayoutManager.FIRST_SCREEN_ID
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.ModelTaskController
import com.android.launcher3.model.WorkspaceItemSpaceFinder
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.DaggerSingletonTracker
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.android.launcher3.util.IntSet
import com.android.launcher3.util.SandboxContext
import dagger.Lazy
import javax.inject.Inject

@LauncherAppSingleton
class SmartspaceModelController
@Inject
constructor(
    @ApplicationContext context: Context,
    private val prefs: LauncherPrefs,
    private val idp: InvariantDeviceProfile,
    private val model: Lazy<LauncherModel>,
    private val spaceFinder: Lazy<WorkspaceItemSpaceFinder>,
    tracker: DaggerSingletonTracker,
) {

    private val isSandbox = context is SandboxContext

    init {
        if (!isSandbox) registerPrefListener(tracker)
    }

    private fun registerPrefListener(tracker: DaggerSingletonTracker) {
        val listener = LauncherPrefChangeListener { key ->
            if (key == SMARTSPACE_ENABLED.sharedPrefKey) onEnabledChanged()
        }
        try {
            prefs.addListener(listener, SMARTSPACE_ENABLED)
            tracker.addCloseable { prefs.removeListener(listener, SMARTSPACE_ENABLED) }
        } catch (ignored: IllegalStateException) {}
    }

    fun getModelItems(): Set<ItemInfo> {
        try {
            if (!prefs.get(SMARTSPACE_ENABLED)) return emptySet()
            if (!prefs.get(SMARTSPACE_PLACED)) {
                if (!isSandbox) MODEL_EXECUTOR.post { enqueuePlacement() }
                return emptySet()
            }
        } catch (ignored: IllegalStateException) {
            return emptySet()
        }
        return setOf(SmartspaceItemInfo(idp.numSearchContainerColumns))
    }

    private fun onEnabledChanged() {
        if (prefs.get(SMARTSPACE_ENABLED)) {
            enqueuePlacement()
        } else {
            prefs.put(SMARTSPACE_PLACED to false)
            model.get().reloadIfActive(TAG)
        }
    }

    private fun enqueuePlacement() {
        model.get().enqueueModelUpdateTask { taskController, dataModel, _ ->
            placeSmartspace(taskController, dataModel)
        }
    }

    private fun placeSmartspace(taskController: ModelTaskController, dataModel: BgDataModel) {
        if (!prefs.get(SMARTSPACE_ENABLED) || prefs.get(SMARTSPACE_PLACED)) return

        val smartspace = SmartspaceItemInfo(idp.numSearchContainerColumns)
        val colliding =
            synchronized(dataModel) {
                dataModel.itemsIdMap.filter {
                    it.container == CONTAINER_DESKTOP &&
                        it.screenId == FIRST_SCREEN_ID &&
                        it.cellY == 0 &&
                        it.cellX < smartspace.spanX
                }
            }

        val placed = arrayListOf<ItemInfo>(smartspace)
        val writer = taskController.getModelWriter()
        colliding.forEach { item ->
            val coords =
                spaceFinder.get().findSpaceForItem(placed, item.spanX, item.spanY, IntSet())
            writer.moveItemInDatabase(
                item,
                CONTAINER_DESKTOP,
                coords.screenId,
                coords.cellX,
                coords.cellY,
            )
            placed.add(item)
        }

        prefs.put(SMARTSPACE_PLACED to true)
        MAIN_EXECUTOR.execute { model.get().reloadIfActive(TAG) }
    }

    private companion object {
        const val TAG = "SmartspaceModelController"
    }
}
