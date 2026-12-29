package com.skyfire.piano.data

/** 云引擎需要的宿主环境信息；App 启动时注入，桌面端留默认值即可。 */
object CloudEnv {
    @Volatile
    var deviceName: String = "android"
}
