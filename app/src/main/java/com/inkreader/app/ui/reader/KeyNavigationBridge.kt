package com.inkreader.app.ui.reader

object KeyNavigationBridge {
    @Volatile
    var onVolumeKey: ((isNext: Boolean) -> Boolean)? = null
}
