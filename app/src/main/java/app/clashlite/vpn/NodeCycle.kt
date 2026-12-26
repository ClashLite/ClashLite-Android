package app.clashlite.vpn

internal fun nextMember(members: IntArray, selected: Int, direct: Boolean): Int? {
    if (direct || members.size < 2) return null
    val position = members.indexOf(selected)
    if (position < 0) return null
    return members[(position + 1) % members.size]
}
