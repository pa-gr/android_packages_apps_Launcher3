/*
 * Copyright (C) 2026 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.smartspace

import android.app.PendingIntent
import android.app.smartspace.SmartspaceAction
import android.app.smartspace.SmartspaceTarget
import android.app.smartspace.SmartspaceTargetEvent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.util.Log
import android.util.SparseArray
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import co.aospa.systemui.smartspace.BcSmartspaceDataProvider
import co.aospa.systemui.smartspace.BcSmartspaceView
import com.android.launcher3.DeviceProfile
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.popup.PopupCategory
import com.android.launcher3.popup.PopupContainer
import com.android.launcher3.popup.PopupData
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR
import com.android.launcher3.util.PluginManagerWrapper
import com.android.launcher3.util.SafeCloseable
import com.android.launcher3.util.ScreenOnTracker
import com.android.launcher3.util.Themes
import com.android.launcher3.views.ActivityContext
import com.android.launcher3.views.UpdateDeferrableView
import com.android.systemui.plugins.BcSmartspaceDataPlugin
import com.android.systemui.plugins.PluginListener

class SmartspaceViewContainer(context: Context, columns: Int) :
    FrameLayout(context),
    PluginListener<BcSmartspaceDataPlugin>,
    DeviceProfile.OnDeviceProfileChangeListener,
    ScreenOnTracker.ScreenOnListener,
    UpdateDeferrableView {

    private val activityContext: ActivityContext = ActivityContext.lookupContext(context)
    private val repository = SmartspaceRepository.INSTANCE.get(context)
    private val screenOnTracker = ScreenOnTracker.INSTANCE.get(context)
    private val pluginManager = PluginManagerWrapper.INSTANCE.get(context)

    private val dataProvider =
        BcSmartspaceDataProvider().apply {
            setEventDispatcher(repository::notifySmartspaceEvent)
            setIntentStarter(
                object : BcSmartspaceDataPlugin.IntentStarter {
                    override fun startIntent(v: View, i: Intent, showOnLockscreen: Boolean) {
                        if (!activityContext.handleIncorrectSplitTargetSelection()) {
                            activityContext.startActivitySafely(v, i, null)
                        }
                    }

                    override fun startPendingIntent(
                        v: View,
                        pi: PendingIntent,
                        showOnLockscreen: Boolean,
                    ) {
                        if (!activityContext.handleIncorrectSplitTargetSelection()) {
                            activityContext.sendPendingIntentWithAnimation(v, pi, null)
                        }
                    }
                }
            )
        }

    private val smartspaceView = dataProvider.getView(context) as BcSmartspaceView

    private var targetsCloseable: SafeCloseable? = null
    private var updatesDeferred = false
    private var pendingTargets: List<SmartspaceTarget>? = null

    init {
        layoutParams = CellLayoutLayoutParams(0, 0, columns, 1).apply { canReorder = false }
        setAddStatesFromChildren(true)
        smartspaceView.apply {
            setAddStatesFromChildren(true)
            setUiSurface(BcSmartspaceDataPlugin.UI_SURFACE_HOME_SCREEN)
            setBgHandler(UI_HELPER_EXECUTOR.handler)
            setScreenOn(screenOnTracker.isScreenOn)
            setPrimaryTextColor(Themes.getAttrColor(context, R.attr.workspaceTextColor))
            setDozeAmount(0f)
            registerDataProvider(dataProvider)
            setOnLongClickListener {
                showMenu()
                true
            }
        }
        addView(
            smartspaceView,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL,
            ),
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onDeviceProfileChanged(activityContext.deviceProfile)
        activityContext.addOnDeviceProfileChangeListener(this)
        screenOnTracker.addListener(this)
        pluginManager.addPluginListener(this, BcSmartspaceDataPlugin::class.java, false)
        targetsCloseable = repository.targets.forEach(MAIN_EXECUTOR, ::onTargetsUpdated)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        activityContext.removeOnDeviceProfileChangeListener(this)
        screenOnTracker.removeListener(this)
        pluginManager.removePluginListener(this)
        targetsCloseable?.close()
        targetsCloseable = null
    }

    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {
        dispatchFreezeSelfOnly(container)
    }

    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {
        dispatchThawSelfOnly(container)
    }

    override fun onDeviceProfileChanged(dp: DeviceProfile) {
        smartspaceView.setHorizontalPaddings(dp.workspaceProfile.getCellHorizontalSpace() / 2)
    }

    override fun onScreenOnChanged(isOn: Boolean) {
        smartspaceView.setScreenOn(isOn)
    }

    override fun onPluginConnected(plugin: BcSmartspaceDataPlugin, pluginContext: Context) {
        smartspaceView.registerDataProvider(plugin)
    }

    override fun onPluginDisconnected(plugin: BcSmartspaceDataPlugin) {
        smartspaceView.registerDataProvider(dataProvider)
    }

    override fun setUpdatesDeferred(isDeferred: Boolean) {
        updatesDeferred = isDeferred
        if (!isDeferred) {
            pendingTargets?.let(dataProvider::onTargetsAvailable)
            pendingTargets = null
        }
    }

    private fun onTargetsUpdated(targets: List<SmartspaceTarget>) {
        if (updatesDeferred) {
            pendingTargets = targets
        } else {
            dataProvider.onTargetsAvailable(targets)
        }
    }

    private fun showMenu() {
        val target = smartspaceView.selectedTarget
        val action = target?.baseAction
        val extras = action?.extras
        val items = buildList {
            if (
                target != null &&
                    action != null &&
                    target.featureType != SmartspaceTarget.FEATURE_WEATHER
            ) {
                add(
                    menuItem(R.drawable.ic_smartspace_dismiss, R.string.smartspace_dismiss) { v ->
                        dismiss(v, target, action)
                    }
                )
            }
            add(
                menuItem(R.drawable.ic_setting, R.string.smartspace_settings) { v ->
                    startActivity(v, settingsIntent(v.context, extras))
                }
            )
            extras.intent(EXTRA_EXPLANATION_INTENT)?.let { intent ->
                add(
                    menuItem(R.drawable.ic_smartspace_info, R.string.smartspace_explain_card) { v ->
                        startActivity(v, intent)
                    }
                )
            }
            extras.intent(EXTRA_FEEDBACK_INTENT)?.let { intent ->
                add(
                    menuItem(R.drawable.ic_smartspace_feedback, R.string.smartspace_feedback) { v ->
                        startActivity(v, intent)
                    }
                )
            }
        }
        PopupContainer.showForMenuItems(
            activityContext,
            smartspaceView.selectedCardView ?: smartspaceView,
            items,
        )
    }

    private fun menuItem(icon: Int, label: Int, action: (View) -> Unit) =
        PopupData(icon, label, PopupCategory.SYSTEM_SHORTCUT) { _, _, v -> action(v) }

    private fun dismiss(view: View, target: SmartspaceTarget, action: SmartspaceAction) {
        repository.notifySmartspaceEvent(
            SmartspaceTargetEvent.Builder(SmartspaceTargetEvent.EVENT_TARGET_DISMISS)
                .setSmartspaceTarget(target)
                .setSmartspaceActionId(action.id)
                .build()
        )
        val intent = action.extras.intent(EXTRA_DISMISS_INTENT) ?: return
        if (intent.component?.className == GSA_TRAMPOLINE_ACTIVITY) {
            startActivity(view, intent)
        } else {
            view.context.sendBroadcast(intent)
        }
    }

    private fun settingsIntent(context: Context, extras: Bundle?): Intent {
        val highlightKey = extras?.getString(EXTRA_SETTINGS_HIGHLIGHT_KEY)
        val intent =
            if (highlightKey != null) {
                Intent(ACTION_ASI_SMARTSPACE_SETTINGS)
                    .setPackage(ASI_PACKAGE)
                    .putExtra(EXTRA_FRAGMENT_ARG_KEY, highlightKey)
            } else {
                Intent(Intent.ACTION_APPLICATION_PREFERENCES)
                    .setPackage(context.packageName)
                    .putExtra(
                        EXTRA_FRAGMENT_ARG_KEY,
                        LauncherPrefs.SMARTSPACE_ENABLED.sharedPrefKey,
                    )
            }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    private fun startActivity(view: View, intent: Intent) {
        try {
            view.context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Unable to start $intent", e)
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to start $intent", e)
        }
    }

    private fun Bundle?.intent(key: String): Intent? = this?.getParcelable(key, Intent::class.java)

    private companion object {
        const val TAG = "SmartspaceViewContainer"
        const val ASI_PACKAGE = "com.google.android.as"
        const val ACTION_ASI_SMARTSPACE_SETTINGS = "android.settings.ASI_SMARTSPACE_SETTINGS"
        const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        const val EXTRA_SETTINGS_HIGHLIGHT_KEY = "settings_highlight_key"
        const val EXTRA_DISMISS_INTENT = "dismiss_intent"
        const val EXTRA_EXPLANATION_INTENT = "explanation_intent"
        const val EXTRA_FEEDBACK_INTENT = "feedback_intent"
        const val GSA_TRAMPOLINE_ACTIVITY =
            "com.google.android.apps.gsa.staticplugins.opa.smartspace.ExportedSmartspaceTrampolineActivity"
    }
}
