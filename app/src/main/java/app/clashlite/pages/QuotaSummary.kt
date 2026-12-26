package app.clashlite.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.clashlite.R
import app.clashlite.demo.Profile
import app.clashlite.ui.*
import app.clashlite.vpn.bytesLabel
import kotlin.math.roundToInt

@Composable
internal fun updateAge(time: Long): String {
    val minutes = (System.currentTimeMillis() - time).coerceAtLeast(0L) / 60000
    return when {
        time <= 0 -> tr(R.string.library_never)
        minutes == 0L -> tr(R.string.library_now)
        minutes < 60 -> tr(R.string.library_minutes, minutes)
        minutes < 1440 -> tr(R.string.library_hours, minutes / 60)
        else -> tr(R.string.library_days, minutes / 1440)
    }
}

@Composable
internal fun QuotaSummary(profile: Profile, compact: Boolean = false) {
    val usage = profile.subscription?.usage ?: return
    val percent = (usage.fraction * 100).roundToInt()
    val ink = if (percent >= 90) palette.error else palette.primary
    if (usage.total > 0 && !compact) {
        val track = palette.surfaceContainer
        val sweep by animateFloatAsState(usage.fraction.coerceIn(0f, 1f) * 360f, tween(280), label = "quota")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                    val stroke = Stroke(width = 7.5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(track, style = stroke)
                    drawArc(ink, -90f, sweep, false, style = stroke)
                }
                Text(
                    "$percent%",
                    color = ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                )
            }
            Column(Modifier.weight(1f)) {
                Caption(tr(R.string.library_remaining))
                Text(
                    bytesLabel(usage.total - usage.used),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                )
                Caption(usage.label)
            }
        }
    } else if (usage.total > 0) {
        Text(
            usage.label + " · $percent%",
            color = ink,
            fontWeight = FontWeight.Medium,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
        Meter(usage.fraction, Modifier.fillMaxWidth().padding(vertical = 8.dp))
    } else if (usage.used > 0) Caption(tr(R.string.quota) + " · " + usage.label)
    usage.expire?.let { expiry ->
        val expired = expiry <= System.currentTimeMillis() / 1000
        Spacer(Modifier.height(6.dp))
        Caption(tr(if (expired) R.string.library_expired else R.string.expiry) + " · " + profile.expiry,
            if (expired) palette.error else palette.onSurfaceVariant)
    }
}
