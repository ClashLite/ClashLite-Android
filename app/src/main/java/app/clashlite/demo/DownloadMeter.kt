package app.clashlite.demo

internal data class DownloadSample(val bytes: Long, val rate: Long) {
    fun remainingSeconds(size: Long): Long? {
        if (bytes >= size) return 0
        if (rate <= 0) return null
        return (size - bytes + rate - 1) / rate
    }
}

// 仅在下载弹窗内采样，按最近两秒的实际字节增量计算速率。停传后速率归零。
internal class DownloadMeter(start: Long) {
    private val samples = ArrayDeque<Pair<Long, Long>>().apply { add(start to 0L) }

    fun sample(bytes: Long, now: Long): DownloadSample {
        if (now <= samples.last().first || bytes < samples.last().second) samples.clear()
        samples.add(now to bytes)
        while (samples.size > 2 && samples[1].first <= now - 2000) samples.removeFirst()
        val (time, count) = samples.first()
        return DownloadSample(bytes, (bytes - count) * 1000 / (now - time).coerceAtLeast(1))
    }
}
