/*
 * Copyright (C) 2026 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.smartspace

import com.android.launcher3.model.data.ItemInfo
import dagger.Module
import dagger.Provides
import dagger.multibindings.ElementsIntoSet
import javax.inject.Named

@Module
abstract class SmartspaceModule {

    companion object {
        @Provides
        @JvmStatic
        @ElementsIntoSet
        @Named("MODEL_ITEMS")
        fun provideSmartspaceItems(controller: SmartspaceModelController): Set<ItemInfo> =
            controller.getModelItems()
    }
}
