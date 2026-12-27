package app.clashlite

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*

import androidx.compose.ui.res.*
import androidx.compose.ui.unit.*
import app.clashlite.home.Home
import app.clashlite.home.minimalGlow
import app.clashlite.demo.DemoState
import app.clashlite.pages.*
import app.clashlite.ui.*
import kotlinx.coroutines.delay
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var active by mutableStateOf(false)
    private var tileConnect by mutableStateOf(false)
    private var shared by mutableStateOf<IncomingShare?>(null)

    // 文本只预填；外部文件需明确点击读取。分享内容不写入 Activity 恢复状态。
    @Suppress("DEPRECATION")
    private fun receive(intent: Intent) {
        if (intent.component?.className == app.clashlite.vpn.TILE_ENTRY) {
            tileConnect = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
            setIntent(Intent(this, MainActivity::class.java))
            return
        }
        if (intent.action != Intent.ACTION_SEND) return
        setIntent(Intent(this, MainActivity::class.java))
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val mime = intent.type?.substringBefore(';')?.lowercase() ?: return
        val image = mime.startsWith("image/")
        val yaml = mime in setOf("text/yaml", "text/x-yaml", "application/yaml", "application/x-yaml")
        if (!image && !yaml && mime != "text/plain") return
        shared = runCatching {
            val uri = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            if (uri != null) {
                require(uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
                    uri.authority != "$packageName.startup")
                require(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                IncomingShare(null, uri, if (image) 3 else 1)
            } else {
                require(!image)
                val text = requireNotNull(intent.getStringExtra(Intent.EXTRA_TEXT)).trim()
                val local = yaml || app.clashlite.demo.isYamlDocument(text)
                require(text.length in 1..(if (local) app.clashlite.demo.YAML_LIMIT else 8192))
                IncomingShare(text, null, if (local) 1 else 2)
            }
        }.getOrElse { IncomingShare("", null, 2) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    // Activity 和弹窗共用语言，避免独立的 Dialog 窗口重新读取系统语言。
    override fun attachBaseContext(base: Context) {
        val language = base.getSharedPreferences("appearance", MODE_PRIVATE).getInt("language", 0)
        val localized = if (language == 0) base else {
            val config = Configuration(base.resources.configuration)
            config.setLocale(if (language == 1) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH)
            base.createConfigurationContext(config)
        }
        super.attachBaseContext(localized)
    }

    override fun onResume() {
        super.onResume()
        active = true
    }

    override fun onPause() {
        active = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            val demo = remember { app.clashlite.demo.Updates.state(applicationContext) }
            var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0)) }
            var accent by remember { mutableIntStateOf(prefs.getInt("accent",0)) }
            var minimal by remember { mutableStateOf(prefs.getBoolean("minimalHome", false)) }
            val language = remember { prefs.getInt("language", 0) }
            val extraCards = remember { prefs.getInt("cards", 15) and 48 }
            val dark = if (theme == 0) isSystemInDarkTheme() else theme == 2
            SideEffect {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
            LiteTheme(dark,accent) {
                Workspace(demo, active, tileConnect, { tileConnect = false }, shared, { shared = null }, extraCards, minimal) {
                    Panel {
                        val system = stringResource(R.string.system)
                        SectionTitle(R.drawable.ic_layers, stringResource(R.string.appearance))
                        ThemeChoices(theme,accent, { choice ->
                            theme = choice
                            prefs.edit().putInt("theme",choice).apply()
                        }) { color ->
                            accent = color
                            prefs.edit().putInt("accent",color).apply()
                        }
                        SettingDivider()
                        Toggle(stringResource(R.string.minimal_home), minimal) {
                            minimal = it
                            prefs.edit().putBoolean("minimalHome", it).apply()
                        }
                        SettingDivider()
                        SettingSelect(stringResource(R.string.lang), listOf(system, "简体中文", "English"), language) {
                            if (language != it) {
                                prefs.edit().putInt("language", it).apply()
                                recreate()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Workspace(demo: DemoState, active: Boolean, tileConnect: Boolean, consumeTile: () -> Unit, shared: IncomingShare?, consumed: () -> Unit,
                      extraCards: Int, minimal: Boolean, settings: @Composable () -> Unit) {
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var settingsSearch by remember(page) { mutableStateOf(false) }
    val notices = remember { mutableStateOf<Pair<Long, String>?>(null) }
    fun say(text: String) {
        notices.value = System.nanoTime() to text
    }
    LaunchedEffect(active, demo.synced) {
        if (active && demo.synced) {
            while (true) {
                for (profile in demo.profiles) {
                    if (!demo.running && !demo.busy && profile.updateDue(System.currentTimeMillis())) demo.updateSubscription(profile.id)
                }
                delay(60_000L)
            }
        }
    }
    val updates = demo.appUpdates
    val appContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(active, updates.automatic, updates.beta, updates.manual) {
        if (active && !appContext.packageName.endsWith(".devicecheck")) {
            val version = appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
            updates.monitor(version) { say(appContext.getString(it)) }
        }
    }
    app.clashlite.vpn.BindVpn(demo, active, page == Page.Home, ::say)
    CompositionLocalProvider(LocalNotice provides notices) {
        if (demo.startupFailure != 0 && !demo.running) StartupFailure(demo)
        LaunchedEffect(tileConnect, active, demo.synced) {
            if (tileConnect && active && demo.synced) {
                consumeTile()
                if (!demo.running && !demo.busy) {
                    if (demo.profile == null) page = Page.Profiles
                    else demo.toggleService()
                }
            }
        }
        val tabs = rememberSaveableStateHolder()
        BackHandler(page != Page.Home) { page = Page.Home }
        NoticeTimeout(notices)
        if (updates.showRelease) updates.release?.let { release ->
            key(release) { UpdateDialog(updates, release, ::say) }
        }
        val minimalPage = page == Page.Home && minimal
        val glow = if (minimalPage) Modifier.minimalGlow(demo.running) else Modifier
        Box(Modifier.fillMaxSize().background(palette.background).then(glow).safeDrawingPadding()) {
            DockFrame(page, { page = it }) { bottom ->
                Column(Modifier.widthIn(max = if (page in listOf(Page.Home, Page.Profiles, Page.Rules)) 1100.dp else 680.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    if (page != Page.Nodes && !minimalPage) PageHeader(page) {
                        if (page == Page.Settings) IconTool(
                            if (settingsSearch) R.drawable.ic_cancel_01 else R.drawable.ic_search_01,
                            stringResource(if (settingsSearch) R.string.cancel else R.string.pref_search)
                        ) { settingsSearch = !settingsSearch }
                    }
                    tabs.SaveableStateProvider(page.name) {
                        when (page) {
                            Page.Home -> Home(demo, active, bottom, extraCards, minimal,
                                { page = it }, ::say)
                            Page.Nodes -> Nodes(demo, bottom, ::say) { page = Page.Profiles }
                            Page.Profiles -> Profiles(demo, bottom, ::say)
                            Page.Rules -> Rules(demo, bottom, ::say)
                            Page.Settings -> Settings(demo, bottom, ::say, settings, settingsSearch, { settingsSearch = false }) { page = it }
                        }
                    }
                }
            }
            NoticeOverlay()
        }
        if (shared != null) key(shared) {
            val sources = listOf(R.string.remote, R.string.local_yaml, R.string.share_link, R.string.qr).map { stringResource(it) }
            val saved = stringResource(R.string.saved)
            ImportProfile(demo, sources, consumed, incoming = shared) {
                consumed()
                page = Page.Profiles
                say(saved)
            }
        }
    }
}
