/*
 * Copyright (C) 2026 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.smartspace

import android.app.smartspace.SmartspaceConfig
import android.app.smartspace.SmartspaceManager
import android.app.smartspace.SmartspaceSession
import android.app.smartspace.SmartspaceTarget
import android.app.smartspace.SmartspaceTargetEvent
import android.content.Context
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.logging.DumpManager
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.DaggerSingletonTracker
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR
import com.android.launcher3.util.ListenableRef
import com.android.launcher3.util.MutableListenableRef
import com.android.systemui.plugins.BcSmartspaceDataPlugin
import java.io.PrintWriter
import javax.inject.Inject

@LauncherAppSingleton
class SmartspaceRepository
@Inject
constructor(
    @ApplicationContext context: Context,
    tracker: DaggerSingletonTracker,
    dumpManager: DumpManager,
) {

    private val executor = UI_HELPER_EXECUTOR
    private val mutableTargets = MutableListenableRef<List<SmartspaceTarget>>(emptyList())
    private val history = ArrayDeque<List<SmartspaceTarget>>()
    private val listener = SmartspaceSession.OnTargetsAvailableListener(::onTargetsAvailable)
    private var session: SmartspaceSession? = null

    val targets: ListenableRef<List<SmartspaceTarget>> = mutableTargets.asListenable()

    init {
        context.getSystemService(SmartspaceManager::class.java)?.let { manager ->
            executor.execute {
                val config =
                    SmartspaceConfig.Builder(context, BcSmartspaceDataPlugin.UI_SURFACE_HOME_SCREEN)
                        .build()
                session =
                    manager.createSmartspaceSession(config).apply {
                        addOnTargetsAvailableListener(executor, listener)
                        requestSmartspaceUpdate()
                    }
            }
            tracker.addCloseable {
                executor.execute {
                    session?.apply {
                        removeOnTargetsAvailableListener(listener)
                        close()
                    }
                    session = null
                }
            }
        }
        tracker.addCloseable(dumpManager.register(::dump))
    }

    fun notifySmartspaceEvent(event: SmartspaceTargetEvent) {
        executor.execute { session?.notifySmartspaceEvent(event) }
    }

    private fun onTargetsAvailable(targets: List<SmartspaceTarget>) {
        val filtered = targets.filter { it.featureType != SmartspaceTarget.FEATURE_HOLIDAY_ALARM }
        synchronized(history) {
            history.addLast(filtered)
            if (history.size > MAX_HISTORY) history.removeFirst()
        }
        mutableTargets.dispatchValue(filtered)
    }

    private fun dump(prefix: String, writer: PrintWriter, args: Array<String>?) {
        writer.println("${prefix}Recent smartspace targets (most recent first)")
        synchronized(history) {
            if (history.isEmpty()) {
                writer.println("$prefix   No data")
                return
            }
            history.reversed().forEach { targets ->
                writer.println("$prefix   Number of targets: ${targets.size}")
                targets.forEach { writer.println("$prefix      $it") }
            }
        }
    }

    companion object {
        private const val MAX_HISTORY = 5

        @JvmField
        val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getSmartspaceRepository)
    }
}
