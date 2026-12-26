package com.motioncontroller.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.motioncontroller.MainActivity
import com.motioncontroller.ui.i18n.LanguagePreferences
import com.motioncontroller.ui.i18n.uiStringsFor
import com.motioncontroller.ui.model.QuickAction
import com.motioncontroller.ui.model.QuickControlModel
import com.motioncontroller.ui.model.QuickTileState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Quick Settings Tile（Phase 5 锁屏快捷控制）。
 *
 * 展示：标题 + 副标题显示「连接 / 运行 / 急停」状态（来自唯一状态源 [ControllerStateHub]，
 * 不伪造业务状态）；服务未运行时为 UNAVAILABLE。
 *
 * 点击（决策是纯函数 [QuickControlModel.tileAction]，JVM 可测）：
 *  - 解锁 → 打开完整 OPERATION（MainActivity.enterOperation 门禁仍生效；服务未运行时冷启动）；
 *  - 锁屏 + 运行中/启动中 → 快捷 STOP（复用 [ControllerService.disarm] 语义：归零 + 清任务，非锁存）；
 *  - 锁屏 + 已急停 / 空闲 → 无动作（复位与启动控制必须解锁后在完整界面完成）。
 *
 * 锁屏 E-STOP 不放 Tile 单击（误触代价 = 锁存 + 完整复位流程），由前台通知的「急停」按钮提供。
 * 长按 Tile 打开系统磁贴设置（系统默认行为，不自定义）。
 */
class QuickControlTileService : TileService() {

    /** 监听期间跟随 UiState 的刷新作用域（onStopListening 结束）。 */
    private var listenScope: CoroutineScope? = null

    /** 上一次真正提交给系统的渲染签名；相同则跳过 updateTile()（Phase 5.1 Iteration 2）。 */
    private var lastRenderKey: String? = null

    override fun onStartListening() {
        super.onStartListening()
        // 每次进入监听都先让本地下一次 publish 真正提交一次，避免复用旧对象后磁贴未刷新。
        lastRenderKey = null
        publish(ControllerStateHub.current)
        listenScope?.cancel()
        listenScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope ->
            scope.launch {
                ControllerStateHub.uiState.collect { publish(it) }
            }
        }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        lastRenderKey = null
        publish(ControllerStateHub.current)
    }

    override fun onStopListening() {
        listenScope?.cancel()
        listenScope = null
        super.onStopListening()
    }

    override fun onDestroy() {
        listenScope?.cancel()
        listenScope = null
        lastRenderKey = null
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val state = ControllerStateHub.current
        val action = QuickControlModel.tileAction(state, locked = isLocked)
        Log.d(TAG, "click: locked=$isLocked action=$action armed=${state.armed} estop=${state.emergencyStopped}")
        when (action) {
            QuickAction.NONE -> Unit
            QuickAction.OPEN_OPERATION -> openOperation()
            QuickAction.QUICK_STOP -> dispatchControlAction(ControllerService.ACTION_QUICK_STOP)
        }
    }

    /** 用真实 UiState 刷新磁贴（状态语义见 [QuickControlModel.derive]）。 */
    private fun publish(state: UiState) {
        val tile = qsTile ?: return
        val strings = uiStringsFor(LanguagePreferences.read(this))
        val snap = QuickControlModel.derive(state, strings)
        // UiState 还包含 logs / predictionAgeMs 等高频字段；只有磁贴展示内容变化时才调用系统 updateTile()。
        val renderKey = QuickControlModel.tileRenderKey(snap, strings)
        if (renderKey == lastRenderKey) return
        lastRenderKey = renderKey
        val newState = when (snap.tileState) {
            QuickTileState.UNAVAILABLE -> Tile.STATE_UNAVAILABLE
            QuickTileState.INACTIVE -> Tile.STATE_INACTIVE
            QuickTileState.ACTIVE -> Tile.STATE_ACTIVE
        }
        if (tile.state != newState) tile.state = newState
        tile.label = strings.appName
        tile.subtitle = snap.headline
        // 无障碍：紧凑磁贴只显示图标时仍可读出状态；stateDescription 只放当前状态，避免重复朗读。
        tile.contentDescription = QuickControlModel.tileContentDescription(snap, strings)
        tile.stateDescription = QuickControlModel.tileStateDescription(snap)
        runCatching { tile.updateTile() }.onFailure {
            Log.w(TAG, "updateTile failed: ${it.message}")
        }
    }

    /** 解锁后进入完整 OPERATION（门禁由 MainActivity 负责；未连接仍落回 PRE-FLIGHT）。 */
    private fun openOperation() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_OPERATION, true)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    REQUEST_OPEN_OPERATION,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }.onFailure {
            Log.w(TAG, "openOperation failed: ${it.message}")
        }
    }

    /**
     * 向已在运行的 [ControllerService] 投递快捷控制命令（与通知按钮同一条
     * onStartCommand 处理路径）。服务未运行时不做任何动作（锁屏启动控制不在本轮范围）。
     */
    private fun dispatchControlAction(action: String) {
        val state = ControllerStateHub.current
        if (!state.serviceRunning && !state.engineLoading) {
            Log.w(TAG, "quick action ignored: service not running ($action)")
            return
        }
        val intent = Intent(this, ControllerService::class.java).setAction(action)
        runCatching { startService(intent) }.onFailure {
            Log.w(TAG, "quick action dispatch failed: ${it.message}")
        }
    }

    companion object {
        private const val TAG = "QsTile"
        private const val REQUEST_OPEN_OPERATION = 2

        /**
         * 通知/Tile 刷新钩子：状态变化时让磁贴在下次可见（或面板已打开）时收到 onStartListening。
         * 由 [ControllerService] 调用（已在其通知节流内）；磁贴未被用户添加时无实际效果。
         */
        fun requestListening(context: Context) {
            runCatching {
                TileService.requestListeningState(
                    context,
                    ComponentName(context, QuickControlTileService::class.java),
                )
            }
        }
    }
}
