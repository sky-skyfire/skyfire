package com.skyfire.piano.data

/**
 * 云曲库索引的同步判据（纯逻辑，可 JVM 单测）。
 *
 * 三个入口（主界面 / 插件预览 / 悬浮窗）都遵循同一规则：
 * - 没有缓存：必须拉全量；
 * - 有缓存但插件没声明版本接口：按旧行为拉全量；
 * - 有缓存且声明了版本接口：版本相同、或版本接口暂时失败，都先用缓存；
 *   只有版本明确不同才拉全量，并把远端版本带回去写缓存。
 */
object CloudSync {

    sealed interface Plan {
        data object UseCache : Plan
        data class Fetch(val versionHint: String?) : Plan
    }

    fun plan(
        hasCache: Boolean,
        hasVersionPath: Boolean,
        cachedVersion: String?,
        remoteVersion: String?,
    ): Plan {
        if (!hasCache) return Plan.Fetch(null)
        if (!hasVersionPath) return Plan.Fetch(null)
        if (remoteVersion == null) return Plan.UseCache
        if (remoteVersion == cachedVersion) return Plan.UseCache
        return Plan.Fetch(remoteVersion)
    }
}
