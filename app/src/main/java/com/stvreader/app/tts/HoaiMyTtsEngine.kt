package com.stvreader.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Bộ tổng hợp và phát giọng đọc độc lập CHỈ sử dụng duy nhất giọng nữ tiếng Việt Hoài My
 * (vi-VN-HoaiMyNeural) qua Microsoft Edge Neural TTS WebSocket.
 */
class HoaiMyTtsEngine(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val onStateChanged: (isPlaying: Boolean, currentParagraph: Int) -> Unit
) {
    companion object {
        const val VOICE_HOAI_MY = "vi-VN-HoaiMyNeural"
        private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        private const val EDGE_WSS_BASE =
            "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
        private const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
        private const val CHROMIUM_MAJOR_VERSION = "143"
        private const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"

        private val SHA256_INITIAL = intArrayOf(
            0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
            0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
        )
        private val SHA256_STATE = intArrayOf(
            0xFD9FBEA2.toInt(), 0x91243CE7.toInt(), 0xBE499094.toInt(), 0xCD2E1E0A.toInt(),
            0x6C006F49, 0x04BD35AB, 0xFEB0A7E4.toInt(), 0x03EFFBD2
        )
        private val SHA256_SCHEDULE = intArrayOf(
            0xEB24BF9E.toInt(), 0x1558691F, 0xA0C09EE2.toInt(), 0x0CFA32BA,
            0xA622EE8C.toInt(), 0xD1DD9491.toInt(), 0xC0DD25A0.toInt(), 0xF9E70AB6.toInt(),
            0xF0C31573.toInt(), 0x7058CE4E, 0x7188E606, 0x00E5AB33,
            0xD258B060.toInt(), 0x72766564
        )
        private val SHA256_K = intArrayOf(
            0x428A2F98, 0x71374491, 0xB5C0FBCF.toInt(), 0xE9B5DBA5.toInt(),
            0x3956C25B, 0x59F111F1, 0x923F82A4.toInt(), 0xAB1C5ED5.toInt(),
            0xD807AA98.toInt(), 0x12835B01, 0x243185BE, 0x550C7DC3,
            0x72BE5D74, 0x80DEB1FE.toInt(), 0x9BDC06A7.toInt(), 0xC19BF174.toInt(),
            0xE49B69C1.toInt(), 0xEFBE4786.toInt(), 0x0FC19DC6, 0x240CA1CC,
            0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
            0x983E5152.toInt(), 0xA831C66D.toInt(), 0xB00327C8.toInt(), 0xBF597FC7.toInt(),
            0xC6E00BF3.toInt(), 0xD5A79147.toInt(), 0x06CA6351, 0x14292967,
            0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13,
            0x650A7354, 0x766A0ABB, 0x81C2C92E.toInt(), 0x92722C85.toInt(),
            0xA2BFE8A1.toInt(), 0xA81A664B.toInt(), 0xC24B8B70.toInt(), 0xC76C51A3.toInt(),
            0xD192E819.toInt(), 0xD6990624.toInt(), 0xF40E3585.toInt(), 0x106AA070,
            0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5,
            0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
            0x748F82EE, 0x78A5636F, 0x84C87814.toInt(), 0x8CC70208.toInt(),
            0x90BEFFFA.toInt(), 0xA4506CEB.toInt(), 0xBEF9A3F7.toInt(), 0xC67178F2.toInt()
        )
        private const val SHA256_ADJ = 0xC9DC06A7.toInt()
        private val CS64_COEFF = arrayOf(
            0xE82E91B1.toInt() to 0xB32700D0.toInt(), 0x44DE24C6 to 0x88DFF51D.toInt(),
            0x3BEB65BC to 0x29514038, 0xC89C5933.toInt() to 0xB328CBDF.toInt(),
            0x8D1EC211.toInt() to 0xD405B4D5.toInt(), 0x314EF5D5 to 0x26E55F3C,
            0xE92491B1.toInt() to 0x607801C6, 0xF0A5B9D5.toInt() to 0x82B2C1FB.toInt(),
            0x06064CF3 to 0xFA51A3DA.toInt(), 0xDA79FA60.toInt() to 0x207CC464,
            0xBED20560.toInt() to 0x3C3C74F3, 0x89F9C9F8.toInt() to 0xD2D14B61.toInt(),
            0x35FA38C6 to 0xBB04A2C1.toInt(), 0xCB49E3C6.toInt() to 0xC5626167.toInt()
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playbackJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    var isPlaying: Boolean = false
        private set

    @Volatile
    var speechRate: Float = 1.0f

    private var paragraphs: List<String> = emptyList()
    private var currentIndex: Int = 0

    fun startReading(cleanParagraphs: List<String>, startIndex: Int = 0) {
        stop()
        paragraphs = cleanParagraphs
        currentIndex = startIndex.coerceIn(0, (cleanParagraphs.size - 1).coerceAtLeast(0))
        if (paragraphs.isEmpty()) return

        isPlaying = true
        onStateChanged(true, currentIndex)
        playbackJob = scope.launch {
            while (isPlaying && currentIndex < paragraphs.size) {
                val text = paragraphs[currentIndex]
                onStateChanged(true, currentIndex)
                try {
                    val mp3Bytes = synthesizeHoaiMyMp3(text, speechRate)
                    if (!isPlaying) break
                    playMp3Sync(mp3Bytes)
                    currentIndex++
                } catch (_: Exception) {
                    isPlaying = false
                    break
                }
            }
            isPlaying = false
            onStateChanged(false, currentIndex)
        }
    }

    fun pause() {
        isPlaying = false
        playbackJob?.cancel()
        mediaPlayer?.let {
            if (it.isPlaying) it.stop()
            it.release()
        }
        mediaPlayer = null
        onStateChanged(false, currentIndex)
    }

    fun stop() {
        pause()
        currentIndex = 0
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun rotr(v: Int, n: Int): Int = (v ushr n) or (v shl (32 - n))
    private fun rol16(v: Int): Int = (v shl 16) or (v ushr 16)
    private fun sigma0(v: Int): Int = rotr(v, 7) xor rotr(v, 18) xor (v ushr 3)
    private fun sigma1(v: Int): Int = rotr(v, 17) xor rotr(v, 19) xor (v ushr 10)

    private fun sha256Rounds(st: IntArray, w: IntArray, firstRound: Int): IntArray {
        var a = st[0]; var b = st[1]; var c = st[2]; var d = st[3]
        var e = st[4]; var f = st[5]; var g = st[6]; var h = st[7]
        for (i in firstRound until 64) {
            val k = if (firstRound == 14 && i == 14) SHA256_ADJ else SHA256_K[i]
            val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
            val ch = g xor (e and (f xor g))
            val t1 = h + s1 + ch + k + w[i]
            val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
            val maj = (a and b) or (c and (a or b))
            val t2 = s0 + maj
            h = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
        }
        return intArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun generateSecMsGecV2(): String {
        val windowsEpochOffset = 11644473600L
        val currentSeconds = System.currentTimeMillis() / 1000L + windowsEpochOffset
        val roundedSeconds = currentSeconds - (currentSeconds % 300L)
        val ticks = roundedSeconds * 10_000_000L
        val data = "$ticks$TRUSTED_CLIENT_TOKEN".toByteArray(Charsets.US_ASCII)

        // Custom SHA256 state for Sec-MS-GEC v2
        val wInit = IntArray(64)
        wInit[14] = ((data[0].toInt() and 0xFF) shl 16) or ((data[1].toInt() and 0xFF) shl 8) or (data[2].toInt() and 0xFF)
        wInit[15] = ((data[3].toInt() and 0xFF) shl 24) or ((data[4].toInt() and 0xFF) shl 16) or ((data[5].toInt() and 0xFF) shl 8) or (data[6].toInt() and 0xFF)
        for (i in 16 until 30) {
            var v = SHA256_SCHEDULE[i - 16]
            if (i - 2 >= 14) v += if (i == 16) (sigma1(wInit[i - 2]) xor 0x000B92C0) else sigma1(wInit[i - 2])
            if (i - 7 >= 14) v += wInit[i - 7]
            if (i - 15 >= 14) v += if (i == 29) (sigma0(wInit[i - 15]) xor 0x059C0B80) else sigma0(wInit[i - 15])
            wInit[i] = v
        }
        wInit[30] = sigma1(wInit[28]) + wInit[23] + sigma0(wInit[15]) + wInit[14] + SHA256_ADJ - SHA256_K[14]
        for (i in 31 until 64) wInit[i] = sigma1(wInit[i - 2]) + wInit[i - 7] + sigma0(wInit[i - 15]) + wInit[i - 16]
        val wRes = sha256Rounds(SHA256_STATE, wInit, 14)
        var state = IntArray(8) { SHA256_INITIAL[it] + wRes[it] }

        val totalLen = 57 + data.size
        val zeroPad = ((55 - totalLen) % 64 + 64) % 64
        val tail = ByteArrayOutputStream().apply {
            write(data, 7, data.size - 7)
            write(0x80)
            repeat(zeroPad) { write(0) }
            val bits = totalLen.toLong() * 8L
            for (shift in 56 downTo 0 step 8) write(((bits ushr shift) and 0xFF).toInt())
        }.toByteArray()

        var off = 0
        while (off < tail.size) {
            val w = IntArray(64)
            for (j in 0 until 16) {
                val p = off + j * 4
                w[j] = ((tail[p].toInt() and 0xFF) shl 24) or ((tail[p + 1].toInt() and 0xFF) shl 16) or ((tail[p + 2].toInt() and 0xFF) shl 8) or (tail[p + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) w[i] = sigma1(w[i - 2]) + w[i - 7] + sigma0(w[i - 15]) + w[i - 16]
            val r = sha256Rounds(state, w, 0)
            state = IntArray(8) { state[it] + r[it] }
            off += 64
        }

        val digest = ByteArray(32)
        for (i in 0 until 8) {
            digest[i * 4] = (state[i] ushr 24).toByte()
            digest[i * 4 + 1] = (state[i] ushr 16).toByte()
            digest[i * 4 + 2] = (state[i] ushr 8).toByte()
            digest[i * 4 + 3] = state[i].toByte()
        }

        // CS64 component
        fun readLe(b: ByteArray, idx: Int): Int =
            (b[idx].toInt() and 0xFF) or ((b[idx + 1].toInt() and 0xFF) shl 8) or ((b[idx + 2].toInt() and 0xFF) shl 16) or ((b[idx + 3].toInt() and 0xFF) shl 24)

        val keyA = readLe(digest, 0) or 1
        val keyB = readLe(digest, 4) or 1
        val factorA = keyA * 0x82893933.toInt()
        val factorB = keyB * 0x82893933.toInt()
        val terms = mutableListOf<Int>()
        val offsets = mutableListOf<Int>()
        CS64_COEFF.forEachIndexed { idx, (c, o) ->
            terms.add(c * if (idx % 2 == 0) factorA else factorB)
            offsets.add(o)
        }
        val prefixed = ByteArray(1 + data.size).apply { System.arraycopy(data, 0, this, 1, data.size) }
        val pad = ((-prefixed.size) % 4 + 4) % 4
        val padded = prefixed.copyOf(prefixed.size + pad)
        val inWords = mutableListOf<Int>()
        for (i in padded.indices step 4) inWords.add(readLe(padded, i))
        if (inWords.size % 2 == 1) inWords.add(0)
        inWords.forEachIndexed { idx, word ->
            var t = word * if (idx % 2 == 0) keyA else keyB
            var o = rol16(word) * if (idx % 2 == 0) 0xEF0569FB.toInt() else 0xC31713DB.toInt()
            if (idx == 0) {
                t += 0xF2F90B1A.toInt() * factorA
                o += 0x0B1A0000
            }
            terms.add(t); offsets.add(o)
        }
        var swapAcc = 0; var swapLast = 0; var csState = 0; var acc = 0
        for (i in terms.indices step 2) {
            val x = terms[i]; val y = terms[i + 1]
            var t = rol16(offsets[i] + x)
            var q = t * 0x76F50F34
            swapAcc += rol16(q) * 0xC3EFEA97.toInt() + q
            t = rol16(offsets[i + 1] + y)
            q = t * 0x1881CE3C
            swapLast = rol16(q) * 0x35BD1EC9 + q
            swapAcc += swapLast
            csState = csState * keyA + x
            csState = rol16(csState) * 0xCF98B111.toInt()
            csState = rol16(csState) * 0x87085B9F.toInt()
            csState = rol16(csState) * 0x12CEB96D
            csState = rol16(csState) * 0x257E1D83
            acc += csState
            t = csState * keyB + y
            t = rol16(t) * 0xA27416F5.toInt()
            t = rol16(t) * 0xD38396FF.toInt()
            csState = rol16(rol16(t) * 0x7C932B89) * 0xBFA49F69.toInt()
            acc += csState
        }
        val cs0 = swapLast xor csState
        val cs1 = swapAcc xor acc
        val csBytes = byteArrayOf(
            cs0.toByte(), (cs0 ushr 8).toByte(), (cs0 ushr 16).toByte(), (cs0 ushr 24).toByte(),
            cs1.toByte(), (cs1 ushr 8).toByte(), (cs1 ushr 16).toByte(), (cs1 ushr 24).toByte()
        )
        val csHex = csBytes.joinToString("") { "%02X".format(it) }
        val shaHex = digest.joinToString("") { "%02X".format(it) }
        return "$csHex-$shaHex"
    }

    private suspend fun synthesizeHoaiMyMp3(text: String, rate: Float): ByteArray =
        suspendCancellableCoroutine { cont ->
            val requestId = UUID.randomUUID().toString().replace("-", "")
            val muid = UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US)
            val secMsGec = generateSecMsGecV2()
            val url = "$EDGE_WSS_BASE?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
                "&ConnectionId=$requestId&Sec-MS-GEC=$secMsGec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"

            val request = Request.Builder()
                .url(url)
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header("Cookie", "muid=$muid;")
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR_VERSION.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR_VERSION.0.0.0"
                )
                .build()

            val audioStream = ByteArrayOutputStream()
            val ratePct = ((rate - 1.0f) * 100).toInt()
            val rateStr = if (ratePct >= 0) "+$ratePct%" else "$ratePct%"
            val timestamp = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date())

            val ws = okHttpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val configMsg = "X-Timestamp:$timestamp\r\n" +
                        "Content-Type:application/json; charset=utf-8\r\n" +
                        "Path:speech.config\r\n\r\n" +
                        "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n"
                    webSocket.send(configMsg)

                    val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                        "<voice name='Microsoft Server Speech Text to Speech Voice (vi-VN, HoaiMyNeural)'>" +
                        "<prosody pitch='+0Hz' rate='$rateStr' volume='+0%'>${escapeXml(text)}</prosody>" +
                        "</voice></speak>"

                    val ssmlMsg = "X-RequestId:$requestId\r\n" +
                        "Content-Type:application/ssml+xml\r\n" +
                        "X-Timestamp:${timestamp}Z\r\n" +
                        "Path:ssml\r\n\r\n$ssml"
                    webSocket.send(ssmlMsg)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val arr = bytes.toByteArray()
                    if (arr.size < 2) return
                    val headerLen = ((arr[0].toInt() and 0xFF) shl 8) or (arr[1].toInt() and 0xFF)
                    val audioStart = headerLen + 2
                    if (audioStart < arr.size) {
                        audioStream.write(arr, audioStart, arr.size - audioStart)
                    }
                }

                override fun onMessage(webSocket: WebSocket, textMsg: String) {
                    if (textMsg.contains("Path:turn.end")) {
                        webSocket.close(1000, "done")
                        if (cont.isActive) cont.resume(audioStream.toByteArray())
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            })

            cont.invokeOnCancellation { ws.cancel() }
        }

    private suspend fun playMp3Sync(bytes: ByteArray) = suspendCancellableCoroutine<Unit> { cont ->
        val tempFile = File.createTempFile("hoaimy_", ".mp3", context.cacheDir)
        tempFile.writeBytes(bytes)

        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(tempFile.absolutePath)
            setOnCompletionListener {
                tempFile.delete()
                release()
                if (cont.isActive) cont.resume(Unit)
            }
            setOnErrorListener { mp, _, _ ->
                tempFile.delete()
                mp.release()
                if (cont.isActive) cont.resume(Unit)
                true
            }
            prepare()
            start()
        }
        mediaPlayer = player
        cont.invokeOnCancellation {
            player.release()
            tempFile.delete()
        }
    }
}
