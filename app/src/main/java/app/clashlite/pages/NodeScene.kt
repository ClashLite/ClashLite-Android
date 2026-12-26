package app.clashlite.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.DemoState
import app.clashlite.ui.*

@Composable
internal fun NodeScene(state: DemoState, bottom: Dp, profiles: () -> Unit) {
    val dark = palette.background.luminance() < .4f
    val direct = state.profile != null
    Column(Modifier.fillMaxSize().padding(bottom = bottom).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (direct) {
            Image(painterResource(if (dark) R.drawable.nodes_direct_dark else R.drawable.nodes_direct_light),
                null,Modifier.widthIn(max = 372.dp).fillMaxWidth().aspectRatio(3f))
        } else {
            Image(painterResource(if (dark) R.drawable.nodes_plane_dark else R.drawable.nodes_plane_light),
                null,Modifier.widthIn(max = 384.dp).fillMaxWidth().aspectRatio(2f).drawWithCache {
                    val dots = buildList {
                        app.clashlite.home.landMask.forEachIndexed { y, row ->
                            row.forEachIndexed { x, c -> if (c == '#') add(Offset(x*4f+2f,y*4f+2f)) }
                        }
                    }
                    val trail = Path().apply {
                        moveTo(74f,104f)
                        cubicTo(105f,78f,169f,74f,172f,106f)
                        cubicTo(175f,137f,122f,129f,145f,97f)
                        cubicTo(168f,65f,222f,64f,237f,70f)
                    }
                    val line = Stroke(1.55f,cap = StrokeCap.Round,pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f,5f)))
                    val ink = if (dark) Color(0xff739ac6) else Color(0xff7d9fc8)
                    onDrawBehind {
                        withTransform({ scale(size.width/384f,size.height/192f,Offset.Zero) }) {
                            drawPoints(dots,PointMode.Points,if (dark) Color(0xff424d5e) else Color(0xffc7d2df),2.3f,StrokeCap.Round)
                            drawPath(trail,ink,style = line)
                            drawCircle(ink,4f,Offset(74f,104f))
                        }
                    }
                })
        }
        Spacer(Modifier.height(18.dp))
        Text(tr(if (direct) R.string.direct else R.string.no_profiles),fontSize = 20.sp,fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        if (direct) {
            LiteAction({ state.setRouteMode(0) }, enabled = !state.busy) { Text(tr(R.string.use_rule_mode)) }
        } else LiteAction(profiles,icon = R.drawable.ic_plus_sign) { Text(tr(R.string.import_title)) }
    }
}
