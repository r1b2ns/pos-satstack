package com.possatstack.app.util

object NativeRuntime {
    private const val TAG = "NativeRuntime"
    private const val JNA_TYPE_REGISTRY = "com.sun.jna.Structure\$FFIType"

    fun initializeJna(): Boolean =
        try {
            Class.forName(JNA_TYPE_REGISTRY, true, NativeRuntime::class.java.classLoader)
            true
        } catch (exception: ClassNotFoundException) {
            AppLogger.error(TAG, "JNA is missing from the app", exception)
            false
        } catch (error: LinkageError) {
            AppLogger.error(TAG, "JNA could not be initialized", error)
            false
        }
}
