package app.clashlite.pages

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.DemoState
import app.clashlite.ui.*
import kotlinx.coroutines.delay

@Composable
internal fun RuleEmpty(state: DemoState, bottom: Dp, say: (String) -> Unit) {
    var importing by remember { mutableStateOf(false) }
    var wave by remember { mutableStateOf(false) }
    val dark = palette.background.luminance() < .4f
    val angle by animateFloatAsState(if (wave) 10f else 0f, tween(450), label = "scarf")
    LaunchedEffect(wave) { if (wave) { delay(450); wave = false } }
    Column(Modifier.fillMaxSize().padding(bottom = bottom).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.widthIn(max = 332.dp).fillMaxWidth().aspectRatio(340f / 172f)
            .clickable(onClickLabel = tr(R.string.scarf_wave)) { wave = true }) {
            Image(painterResource(if (dark) R.drawable.rules_scene_dark else R.drawable.rules_scene_light),
                null, Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.horizontalGradient(0f to Color.Transparent, .21f to Color.White,
                            .79f to Color.White, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    })
            Image(painterResource(if (dark) R.drawable.rules_scarf_tail_dark else R.drawable.rules_scarf_tail_light),
                null, Modifier.matchParentSize().graphicsLayer {
                    transformOrigin = TransformOrigin(163f / 340f,112f / 172f)
                    rotationZ = angle
                })
            Image(painterResource(if (dark) R.drawable.rules_collar_dark else R.drawable.rules_collar_light),
                null, Modifier.matchParentSize())
        }
        Spacer(Modifier.height(20.dp))
        Text(tr(R.string.rule_empty_title), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(tr(R.string.rule_empty_hint), Modifier.padding(horizontal = 16.dp,vertical = 10.dp),
            fontSize = 14.sp, color = palette.onSurfaceVariant, textAlign = TextAlign.Center)
        LiteAction({ importing = true }, icon = R.drawable.ic_plus_sign) { Text(tr(R.string.import_title)) }
    }
    if (importing) {
        val sources = listOf(R.string.remote, R.string.local_yaml, R.string.share_link, R.string.qr).map { tr(it) }
        val saved = tr(R.string.saved)
        ImportProfile(state, sources, { importing = false }) { importing = false; say(saved) }
    }
}
