package app.clashlite.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.clashlite.ui.palette

internal fun countryFlag(code: String): String =
    if (code.length == 2 && code.all { it in 'A'..'Z' })
        code.map { String(Character.toChars(0x1f1e6 + (it - 'A'))) }.joinToString("") else ""

private val cities = """
Los Angeles=洛杉矶
San Francisco=旧金山
San Jose=圣何塞
San Diego=圣迭戈
Santa Clara=圣克拉拉
Sunnyvale=森尼韦尔
Fremont=弗里蒙特
Mountain View=山景城
Irvine=尔湾
Portland=波特兰
Seattle=西雅图
Las Vegas=拉斯维加斯
Phoenix=菲尼克斯
Denver=丹佛
Dallas=达拉斯
Houston=休斯敦
Chicago=芝加哥
Atlanta=亚特兰大
Miami=迈阿密
Boston=波士顿
New York=纽约
New York City=纽约
Newark=纽瓦克
Washington=华盛顿
Ashburn=阿什本
Toronto=多伦多
Vancouver=温哥华
Montreal=蒙特利尔
London=伦敦
Manchester=曼彻斯特
Paris=巴黎
Frankfurt=法兰克福
Frankfurt am Main=法兰克福
Amsterdam=阿姆斯特丹
Rotterdam=鹿特丹
Berlin=柏林
Munich=慕尼黑
Zurich=苏黎世
Milan=米兰
Madrid=马德里
Dublin=都柏林
Warsaw=华沙
Stockholm=斯德哥尔摩
Helsinki=赫尔辛基
Moscow=莫斯科
Istanbul=伊斯坦布尔
Dubai=迪拜
Mumbai=孟买
New Delhi=新德里
Tokyo=东京
Shinjuku=新宿
Shibuya=涩谷
Osaka=大阪
Yokohama=横滨
Nagoya=名古屋
Seoul=首尔
Busan=釜山
Hong Kong=香港
Kowloon=九龙
Tsuen Wan=荃湾
Taipei=台北
New Taipei=新北
Taichung=台中
Kaohsiung=高雄
Macau=澳门
Macao=澳门
Singapore=新加坡
Beijing=北京
Shanghai=上海
Guangzhou=广州
Shenzhen=深圳
Hangzhou=杭州
Nanjing=南京
Chengdu=成都
Chongqing=重庆
Wuhan=武汉
Qingdao=青岛
Tianjin=天津
Bangkok=曼谷
Kuala Lumpur=吉隆坡
Manila=马尼拉
Jakarta=雅加达
Hanoi=河内
Ho Chi Minh City=胡志明市
Sydney=悉尼
Melbourne=墨尔本
Auckland=奥克兰
São Paulo=圣保罗
""".trim().lines().associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }

internal fun cityLabel(city: String, chinese: Boolean) =
    if (chinese) cities[city.trim().lowercase()] ?: city else city

@Composable
internal fun RegionMap(code: String, country: String) {
    val (lon, lat) = regionCenters[code] ?: return
    val top = (lat + 25.2f).coerceIn(-18f,80f)
    val pin = ((top - lat) / 42f).coerceIn(.17f,.83f)
    val ink = palette.primary
    val ring = palette.surface
    BoxWithConstraints(Modifier.widthIn(max = 370.dp).fillMaxWidth().aspectRatio(240f/108f)) {
        Canvas(Modifier.matchParentSize()) {
            val step = size.width / 240f
            for (r in 0 until 19) for (c in 0 until 43) {
                val u = (c + .5f) * 5.5f / 240f
                val v = (r + .5f) * 5.5f / 108f
                val x = ((lon + (u - .48f) * 86f + 540f) % 360f * 96 / 360).toInt()
                val y = ((80f - top + v * 42f) * 48 / 140).toInt()
                if (landMask.getOrNull(y)?.getOrNull(x) != '#') continue
                val fade = ((u - .04f) / .34f).coerceIn(0f,1f) * minOf(1f,(1-u)/.08f,v/.14f,(1-v)/.14f)
                drawCircle(ink.copy(.44f * fade), step * 1.36f, Offset(size.width*u,size.height*v))
            }
            val center = Offset(size.width*.48f,size.height*pin)
            drawCircle(ink.copy(.11f),17*step,center)
            drawCircle(ink.copy(.22f),9.5f*step,center)
            drawCircle(ring,5.2f*step,center)
            drawCircle(ink,3.6f*step,center)
        }
        Text(country, Modifier.offset(x = maxWidth*.54f, y = maxHeight*pin - 11.dp).widthIn(max = maxWidth*.45f),
            color = ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
