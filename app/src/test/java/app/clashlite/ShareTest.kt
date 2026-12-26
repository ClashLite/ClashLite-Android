package app.clashlite

import app.clashlite.pages.shareMatrix
import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.qrcode.detector.Detector
import org.junit.Assert.*
import org.junit.Test

class ShareTest {
    @Test fun qrRoundTrip() {
        for (text in listOf("https://example.org/sub?a=123&b=%2F", "ss://test@example.org:443#东京")) {
            val detected = Detector(shareMatrix(text)).detect()
            assertEquals(text, Decoder().decode(detected.bits).text)
        }
    }

    @Test fun invalidCodeIsNotTruncated() {
        for (text in listOf("", "界".repeat(1200))) {
            assertThrows(IllegalArgumentException::class.java) { shareMatrix(text) }
        }
    }
}
