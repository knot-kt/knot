package dev.knotkt.design.m3

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf

/**
 * Jetpack Navigation 3 style user-owned typed back stack controller.
 */
@Stable
class KnotNavBackStack<K : Any>(initialRoot: K) {
    private val _entries = mutableStateListOf(initialRoot)

    val entries: List<K>
        get() = _entries

    val current: K
        get() = _entries.last()

    val canPop: Boolean
        get() = _entries.size > 1

    fun push(key: K) {
        if (_entries.lastOrNull() == key) return
        _entries.add(key)
    }

    fun pop(): Boolean {
        if (_entries.size <= 1) return false
        _entries.removeAt(_entries.lastIndex)
        return true
    }

    fun switchRoot(rootKey: K) {
        if (_entries.size == 1 && _entries[0] == rootKey) return
        _entries.clear()
        _entries.add(rootKey)
    }

    fun navigateDeepLink(rootTab: K, detailKey: K) {
        _entries.clear()
        _entries.add(rootTab)
        if (detailKey != rootTab) {
            _entries.add(detailKey)
        }
    }
}
