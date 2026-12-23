package com.lbj.railwaywarning

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Decoder reconstructed from the original LBJ.apk LbjDecodeService and
 * SerialService.startReading implementation.
 *
 * The original serial framing starts at "第N条记录" and completes when
 * the "电池电压" line arrives. Bytes are accumulated until LF before UTF-8
 * decoding, so split multibyte characters are not corrupted.
 */
data class LbjDecodedRecord(
    val receiveTime: String = "",
    val direction: String = "",
    val trainNumber: String = "",
    val trainType: String = "",
    val leadingLocomotive: String = "",
    val locomotiveRegNumber: String = "",
    val speed: String = "",
    val line: String = "",
    val mileage: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val signalStrength: String = "",
    val signalQuality: String = "",
    val batteryVoltage: String = "",
    val rawBlock: String = ""
)

class LbjStreamDecoder {
    private val lineBytes = ByteArrayOutputStream()
    private val block = StringBuilder()
    private var inWarningBlock = false

    private val recordStart = Regex("第\\s*\\d+\\s*条记录")
    private val labels = listOf(
        "接收时间", "数据类型", "上行列车", "下行列车", "运行速度", "速度",
        "线路名称", "公里标", "里程位置", "本务机车", "列车类型", "注册号码",
        "北纬", "东经", "信号强度", "信号质量", "电池电压"
    )
    private val labelPattern = Regex(labels.joinToString("|") { Regex.escape(it) })

    @Synchronized
    fun reset() {
        lineBytes.reset()
        block.setLength(0)
        inWarningBlock = false
    }

    @Synchronized
    fun feedBytes(bytes: ByteArray, length: Int = bytes.size): List<LbjDecodedRecord> {
        val records = mutableListOf<LbjDecodedRecord>()
        for (i in 0 until length.coerceIn(0, bytes.size)) {
            val b = bytes[i]
            if (b == 10.toByte()) {
                val line = lineBytes.toByteArray().toString(Charsets.UTF_8).trimEnd('\r')
                lineBytes.reset()
                acceptLine(line)?.let(records::add)
            } else {
                lineBytes.write(b.toInt())
            }
        }
        return records
    }

    @Synchronized
    fun feedText(text: String): List<LbjDecodedRecord> =
        feedBytes(text.toByteArray(Charsets.UTF_8))

    private fun acceptLine(line: String): LbjDecodedRecord? {
        if (recordStart.containsMatchIn(line)) {
            block.setLength(0)
            inWarningBlock = true
        }
        if (!inWarningBlock) return null

        block.append(line).append('\n')
        if (!line.contains("电池电压")) return null

        val raw = block.toString()
        block.setLength(0)
        inWarningBlock = false

        // The original decoder explicitly discards LBJ time-report blocks.
        if (raw.replace(Regex("\\s+"), "").contains("数据类型：LBJ报时") ||
            raw.replace(Regex("\\s+"), "").contains("数据类型:LBJ报时")) return null

        return parseBlock(raw)
    }

    private fun parseBlock(raw: String): LbjDecodedRecord {
        // Matches the original preprocessRaw normalization: remove whitespace
        // and convert the full-width colon to an ASCII colon.
        val normalized = raw.replace(Regex("\\s+"), "").replace('：', ':')
        val matches = labelPattern.findAll(normalized).toList()
        val values = linkedMapOf<String, String>()

        for (i in matches.indices) {
            val match = matches[i]
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else normalized.length
            val chunk = normalized.substring(match.range.first, end)
            values[match.value] = chunk.removePrefix(match.value).trimStart(':')
        }

        val up = values["上行列车"].orEmpty()
        val down = values["下行列车"].orEmpty()
        val directionChunk = if (up.isNotEmpty()) up else down
        val direction = when {
            up.isNotEmpty() -> "上行"
            down.isNotEmpty() -> "下行"
            else -> ""
        }
        val trainMatch = Regex("[上下]行列车[:：]?([A-Z]?\\d+)").find(
            if (up.isNotEmpty()) "上行列车:$up" else "下行列车:$down"
        )

        fun firstNumber(vararg candidates: String?): String {
            for (candidate in candidates) {
                if (!candidate.isNullOrBlank()) {
                    Regex("[-\\d.]+").find(candidate)?.value?.let { return it }
                }
            }
            return ""
        }

        val speedText = values["运行速度"] ?: values["速度"]
        val speed = Regex("(\\d+)").find(speedText.orEmpty())?.value.orEmpty()
        val mileage = firstNumber(values["里程位置"], values["公里标"])

        return LbjDecodedRecord(
            receiveTime = SimpleDateFormat("yyyy年M月d日HH时mm分ss秒", Locale.getDefault()).format(Date()),
            direction = direction,
            trainNumber = trainMatch?.groupValues?.getOrNull(1).orEmpty(),
            trainType = values["列车类型"].orEmpty(),
            leadingLocomotive = values["本务机车"].orEmpty(),
            locomotiveRegNumber = values["注册号码"].orEmpty(),
            speed = speed,
            line = values["线路名称"].orEmpty(),
            mileage = mileage,
            latitude = values["北纬"].orEmpty(),
            longitude = values["东经"].orEmpty(),
            signalStrength = firstNumber(values["信号强度"]),
            signalQuality = values["信号质量"].orEmpty(),
            batteryVoltage = firstNumber(values["电池电压"]),
            rawBlock = raw
        )
    }
}
