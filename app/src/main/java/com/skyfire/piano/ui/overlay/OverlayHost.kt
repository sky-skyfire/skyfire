package com.skyfire.piano.ui.overlay

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * 悬浮窗里的 Compose 需要一个 LifecycleOwner / SavedStateRegistryOwner，
 * 否则 ComposeView 建不出 recomposer，界面一帧都不画。
 */
class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val registry = LifecycleRegistry(this)
    private val savedController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    fun create() {
        savedController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        store.clear()
    }
}

fun ComposeView.attachOwners(owner: OverlayLifecycleOwner) {
    setViewTreeLifecycleOwner(owner)
    setViewTreeSavedStateRegistryOwner(owner)
    setViewTreeViewModelStoreOwner(owner)
}

fun View.detachCompose() {
    (this as? ComposeView)?.disposeComposition()
}

/** 极简的比例格式化：毫秒 → m:ss。手写拼接，不用 String.format（每行每帧都会调）。 */
fun formatMs(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000).toInt()
    val s = total % 60
    return (total / 60).toString() + ":" + if (s < 10) "0$s" else s.toString()
}

fun speedLabel(v: Float): String {
    val r = Math.round(v * 10f) / 10f
    return if (r == r.toInt().toFloat()) "${r.toInt()}.0x" else "${r}x"
}

@Suppress("unused")
private val keepComposableImport: (@Composable () -> Unit)? = null
