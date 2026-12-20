package com.motioncontroller.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 进程内 [UiState] 发布点（Phase 5 锁屏快捷控制）。
 *
 * 唯一状态源仍然只有 [UiState]，且唯一写入者是 [ControllerService]（`_uiState` 直接引用
 * 本对象的 flow，见 ControllerService 字段声明）。这里只是把同一份 flow 暴露给**同进程**的
 * 快捷入口（Quick Settings Tile / 通知刷新），让它们在不绑定服务的前提下同步读到最新状态：
 * Tile 的 onStartListening 生命周期很短，绑定开销与竞态不值得。
 *
 * 服务销毁时 [reset] 回默认值：进程里没有服务在跑时，快捷入口不应继续展示旧状态。
 */
object ControllerStateHub {

    private val _uiState = MutableStateFlow(UiState())

    val uiState: StateFlow<UiState> get() = _uiState

    /** 同步读取当前状态（Tile onClick / onStartListening 用）。 */
    val current: UiState get() = _uiState.value

    /** 仅供 [ControllerService] 写入（保持单写者约定）。 */
    internal val mutableState: MutableStateFlow<UiState> get() = _uiState

    /** 服务销毁时重置（服务未运行 = 快捷入口显示「服务未运行」，不保留旧状态）。 */
    fun reset() {
        _uiState.value = UiState()
    }
}
