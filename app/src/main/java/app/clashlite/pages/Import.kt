package app.clashlite.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*

private fun decode(bitmap: Bitmap): String {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val source = RGBLuminanceSource(w, h, pixels)
    fun read(input: LuminanceSource) = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(input)),
        mapOf(DecodeHintType.TRY_HARDER to true)).text
    return runCatching { read(source) }.getOrElse {
        // 对话框截图可能有深色遮罩与正文干扰，再试居中的正方形区域。
        val side = minOf(w, h)
        read(source.crop((w - side) / 2, (h - side) / 2, side, side))
    }
}

private fun image(bytes: ByteArray): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outWidth in 1..16384 && options.outHeight in 1..16384)
    options.inJustDecodeBounds = false
    // 部分系统初始抽样倍率为 0。按 1 起算，再以 2 的幂降低解码峰值。
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}

@Composable
internal fun ShareCode(profile: Profile, close: () -> Unit) {
    val encrypted = profile.subscription?.encryptedLink ?: return
    LiteDialog(tr(R.string.share_qr), close, secure = true) {
        val focused = LocalWindowInfo.current.isWindowFocused
        var visible by remember(encrypted, focused) { mutableStateOf(false) }
        Caption(profile.name)
        Caption(tr(R.string.share_note))
        if (focused && visible) {
            val image by produceState<kotlin.Result<androidx.compose.ui.graphics.ImageBitmap>?>(null, encrypted) {
                value = withContext(Dispatchers.Default) {
                    runCatching {
                        val link = requireNotNull(revealLink(encrypted))
                        val matrix = shareMatrix(link)
                        val size = matrix.width
                        Bitmap.createBitmap(IntArray(size * size) {
                            if (matrix[it % size, it / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                        }, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
                    }
                }
            }
            val bitmap = image?.getOrNull()
            when {
                bitmap != null -> Image(bitmap, tr(R.string.share_qr),
                    Modifier.size(240.dp).align(Alignment.CenterHorizontally),
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                image?.isFailure == true -> EmptyHint(tr(R.string.qr_unavailable))
                else -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        }
        LiteTool({ visible = !visible }, Modifier.align(Alignment.CenterHorizontally), enabled = focused) {
            Text(tr(if (visible) R.string.hide_qr else R.string.show_qr))
        }
    }
}

internal fun shareMatrix(link: String): com.google.zxing.common.BitMatrix {
    require(link.isNotBlank() && link.toByteArray().size <= 2953)
    return QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 720, 720,
        mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
}

internal class IncomingShare(val text: String?, val uri: Uri?, val source: Int)

@Composable
internal fun ImportProfile(state: DemoState, sources: List<String>, close: () -> Unit, incoming: IncomingShare? = null,
                  replacing: Profile? = null, saved: () -> Unit) {
    val initial = incoming?.text
    var source by remember { mutableIntStateOf(incoming?.source ?: 0) }
    var attachment by remember { mutableStateOf(incoming?.uri) }
    val defaultName = replacing?.name ?: (tr(R.string.profile_default) + " " + state.nextId)
    var name by remember { mutableStateOf(defaultName) }
    var input by remember { mutableStateOf(initial.orEmpty()) }
    var error by remember { mutableIntStateOf(if (initial == "") R.string.check_fail else 0) }
    var result by remember { mutableStateOf<Inspection?>(null) }
    var busy by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(emptySet<String>()) }
    var pendingSite by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var fileSources by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val invalid = Profile(replacing?.id ?: state.nextId, name.trim()).matchesName(state.profiles)
    var candidate by remember(replacing) { mutableStateOf<Profile?>(null) }
    fun replace(text: String) {
        pendingSite = null
        allowed = emptySet()
        input = text
        result = null
        candidate = null
        error = 0
    }
    fun read(uri: Uri?, preview: Bitmap? = null) {
        if (uri == null && preview == null) return
        val qr = source == 3
        replace("")
        busy = true
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    if (preview != null) decode(preview)
                    else {
                        require(uri?.scheme == "content")
                        val bytes = context.contentResolver.openInputStream(requireNotNull(uri))!!.use {
                            it.bounded(if (qr) 8 * 1024 * 1024 else YAML_LIMIT)
                        }
                        if (qr) decode(image(bytes)) else bytes.decodeToString(throwOnInvalidSequence = true)
                    }
                }.getOrNull()
            }
            busy = false
            if (text == null) state.warn(if (qr) R.string.scan_fail else R.string.read_fail)
            else {
                if (!qr && incoming?.uri == uri && !isYamlDocument(text)) source = 2
                replace(text.trim().removePrefix("\uFEFF"))
            }
        }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uri = result.data?.data ?: result.data?.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            if (uri == null) state.warn(R.string.read_fail) else read(uri)
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { read(null, it) }
    fun cancel() { if (input.isBlank()) close() else discard = true }
    LiteDialog(tr(if (replacing == null) R.string.import_title else R.string.change_link), ::cancel, tr(R.string.cancel), secure = true) {
        Caption(tr(R.string.import_notice))
        if (replacing != null) Caption(tr(R.string.change_link_note))
        if (!busy && replacing == null) Options(sources, source) { if (it != source) { source = it; attachment = null; replace("") } }
        Entry(name, R.string.name, invalid) { name = it }
        if (invalid) Caption(tr(R.string.empty_name), palette.error)
        if (!busy) {
            attachment?.let { uri ->
                LiteTool({ attachment = null; read(uri) }) {
                    Text(tr(if (source == 3) R.string.shared_image else R.string.shared_file))
                }
            }
            LiteField(input, tr(if (source == 1) R.string.input_yaml else R.string.source_text),
                error = error != 0, keyboard = if (source == 1) androidx.compose.ui.text.input.KeyboardType.Text else androidx.compose.ui.text.input.KeyboardType.Uri,
                minLines = if (source == 1) 3 else 1,
                maxLines = if (source == 1) 5 else 1, icon = if (source == 1) null else R.drawable.ic_link_01,
                update = ::replace)
            if (source == 1 || source == 3) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LiteTool({
                        fileSources = true
                    }) { Text(tr(if (source == 1) R.string.choose_file else R.string.choose_image)) }
                    if (source == 3) LiteTool({
                        runCatching { camera.launch(null) }.onFailure { state.warn(R.string.scan_fail) }
                    }) { Text(tr(R.string.scan)) }
                }
            }
        }
        pendingSite?.let { site ->
            Caption(tr(R.string.provider_permission))
            Text(site)
            LiteTool({ allowed = allowed + site; pendingSite = null }) { Text(tr(R.string.allow_site)) }
        }
        if (error != 0) Caption(tr(error), palette.error)
        result?.let {
            if (replacing != null && candidate == null) Caption(tr(R.string.yaml_invalid), palette.error)
            if (replacing != null && candidate != null) Changes(replacing, requireNotNull(candidate))
            if (it.count > 0) Caption(tr(R.string.import_count) + " · " + it.count)
            if (it.managed.isNotEmpty()) Caption(tr(R.string.managed) + " · " + it.managed.joinToString())
        }
        DialogFooter(divided = true) {
            LiteTool(::cancel) { Text(tr(R.string.cancel)) }
            LiteAction({
                val ready = result
                if (ready == null) {
                    busy = true
                    val raw = input
                    scope.launch {
                        var failure = 0
                        var site: String? = null
                        val permitted = allowed
                        val (inspection, replacement) = withContext(Dispatchers.IO) {
                            val item = resolveImport(raw, source, permitted, { site = it }) { failure = it }
                            val next = if (item != null && replacing != null && item.remote)
                                replacing.refreshed(item.toSubscription(), System.currentTimeMillis()) else null
                            item to next
                        }
                        result = inspection
                        candidate = replacement
                        pendingSite = site
                        error = when {
                            result != null || site != null -> 0
                            raw.trim().startsWith("wireguard://", true) -> R.string.wireguard_yaml
                            failure != 0 -> { state.log(failure, false); state.warn(failure); 0 }
                            source == 1 -> { state.log(R.string.import_profile_error, false); state.warn(R.string.import_profile_error); 0 }
                            raw.trim().startsWith("https://", true) -> { state.log(R.string.download_failed, false); state.warn(R.string.download_failed); 0 }
                            else -> R.string.check_fail
                        }
                        if (inspection != null && (replacing == null || replacement != null)) state.warn(R.string.check_pass)
                        busy = false
                    }
                } else if (replacing != null) {
                    when {
                        state.profile?.id == replacing.id && (state.busy || state.running) ->
                            state.warn(R.string.stop_before_change)
                        state.profiles.find { it.id == replacing.id } != replacing -> state.warn(R.string.conflict)
                        candidate == null -> error = R.string.yaml_invalid
                        else -> {
                            state.save(requireNotNull(candidate).copy(name = name.trim()), true)
                            saved()
                        }
                    }
                } else {
                    val data = ready.toSubscription()
                    val kind = if (ready.remote) 0 else source
                    state.save(Profile(state.nextId, name.trim(), kind, inventory = data.entries.indices.toList(),
                        detected = ready.count, subscription = data,
                        updated = if (ready.remote) System.currentTimeMillis() else 0L))
                    saved()
                }
            }, enabled = !invalid && !busy && pendingSite == null && input.isNotBlank() &&
                (replacing == null || result == null || candidate != null)) {
                Text(tr(if (busy) R.string.testing else if (result == null) R.string.check_profile
                    else if (replacing != null) R.string.confirm_replace else R.string.confirm_import))
            }
        }
    }
    if (fileSources) FileSourceDialog(
        context = context,
        mime = if (source == 1) "*/*" else "image/*",
        close = { fileSources = false },
        launch = { intent -> runCatching { file.launch(intent) }.onFailure { state.warn(R.string.read_fail) } }
    )
    if (discard) LiteDialog(tr(R.string.discard), { discard = false }, tr(R.string.keep)) {
        Caption(tr(R.string.discard_note))
        DialogFooter {
            LiteTool({ discard = false }, tone = Tone.Accent) { Text(tr(R.string.keep)) }
            LiteTool(close, tone = Tone.Danger, icon = R.drawable.ic_delete_02) { Text(tr(R.string.discard)) }
        }
    }
}
