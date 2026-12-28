package app.clashlite

import app.clashlite.vpn.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class RoutingEngineTest {
    @Test fun packageOwnershipAndCompiledTables() {
        val red = "com.xingin.xhs"
        val source = SourceRules(listOf("DOMAIN,www.bilibili.com,PROXY",
            "DOMAIN,blocked.invalid,REJECT", "MATCH,DIRECT"))
        val routes = linkedMapOf("app:$red" to 1, "app:com.tencent.mm" to 2,
            "app:com.spotify.music" to 0, "site:override.invalid" to 2)
        fun emit(name: String, policy: Policy, mode: Int = 0) {
            val table = listOf("", "mainland", "overseas")[policy.preset]
            val lines = if (table.isEmpty()) emptySequence() else
                File("src/main/res/raw/$table.yaml").readText().lineSequence()
            val rules = compileRules(mode, 2, policy, source, lines, geo = true)
            val names = rules.flatMap(::rulePackages).toSet()
            val expected = buildSet {
                if (mode == 0 && policy.smartApps && policy.preset != 0) addAll(presetApps.keys)
                if (mode == 0 && policy.routes.isNotEmpty()) addAll(listOf(red, "com.tencent.mm", "com.spotify.music"))
            }
            assertEquals(expected, names)
            for (pkg in names) assertEquals(pkg, uniqueApp(arrayOf(pkg), names))
            assertNull(uniqueApp(arrayOf(red, "other.app"), names))
            assertNull(uniqueApp(arrayOf("$red.extra"), names))
            assertNull(uniqueApp(null, names))
            // 交给同版本 Rust 路由引擎，避免只用预览器验证自身。
            System.getProperty("routing.output")?.let {
                File(it).mkdirs()
                File(it, "$name.rules").writeText(rules.joinToString("\n"))
            }
        }
        for (id in 0..2) {
            val p = Policy(preset = id, proxy = 1.inv(), smartApps = true)
            emit("apps$id", p.copy(routes = routes))
            emit("site$id", p.copy(routes = routes, routeOrder = listOf("site:override.invalid")))
            if (id > 0) {
                emit("auto$id", p)
                emit("off$id", p.copy(smartApps = false))
                emit("profile$id", p.copy(preferSmart = false))
            }
        }
        for (mode in 1..2) emit("mode$mode", Policy(1, routes = routes, smartApps = true), mode)
    }
}
