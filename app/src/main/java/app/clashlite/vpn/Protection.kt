package app.clashlite.vpn

import app.clashlite.demo.*

internal fun Profile.canRestore(current: Int, mode: Int) =
    id == current && mode in 0..2 && !subscription?.sealedNodes.isNullOrBlank() &&
        consistent() && exit in nodes

internal data class Protection(val always: Boolean? = null, val lockdown: Boolean? = null) {
    val managed get() = always == true || lockdown == true
}
