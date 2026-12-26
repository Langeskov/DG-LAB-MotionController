package com.motioncontroller.ml

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/**
 * Phase 6 Stage 6.4：历史缓冲 250 → 160 的严格差分验证。
 *
 * 旧参考只在测试内构造 `SlidingWindowBuffer(150, 50, 250)`；被测为生产默认（150/50/160）。
 * 对每个产窗时刻断言：
 *  - 新/旧产出窗口的 totalFrames 序列完全一致；
 *  - 旧窗口行数 = min(T, 250)，新窗口行数 = min(T, 160)（防止只测 T=150 的空洞等价）；
 *  - 进入模型的前 150 行原始帧逐位一致；
 *  - `FeatureExtractor.transform(rows)` 的最后 150×24 特征逐位一致（Double.doubleToRawLongBits，0 ULP）；
 *  - 分段（reset / >200ms 断段 / golden 真实分段）不跨段、窗口内容一致。
 *
 * 任一断言失败即说明 250→160 不等价：应回退 250，绝不放宽容差或改 golden。
 */
class HistoryCapacityDifferentialTest {

    private val extractorOld = FeatureExtractor()
    private val extractorNew = FeatureExtractor()

    private data class Capture(
        val segment: Int,
        val totalFrames: Long,
        val bufferRows: Int,
        val model: Array<DoubleArray>,
        val tailRaw: Array<DoubleArray>,
    )

    private class DifferentialResult(
        val old: List<Capture>,
        val new: List<Capture>,
    )

    private fun capture(
        extractor: FeatureExtractor,
        segment: Int,
        totalFrames: Long,
        rows: Array<DoubleArray>,
    ): Capture {
        val all = extractor.transform(rows)
        assertEquals("transform 输出行数应等于输入行数", rows.size, all.size)
        val offset = all.size - SlidingWindowBuffer.DEFAULT_WINDOW_SIZE
        val model = Array(SlidingWindowBuffer.DEFAULT_WINDOW_SIZE) { r -> all[offset + r].copyOf() }
        val rawOffset = rows.size - SlidingWindowBuffer.DEFAULT_WINDOW_SIZE
        val tail = Array(SlidingWindowBuffer.DEFAULT_WINDOW_SIZE) { r -> rows[rawOffset + r].copyOf() }
        return Capture(segment, totalFrames, rows.size, model, tail)
    }

    private fun assertExact(label: String, expected: Array<DoubleArray>, actual: Array<DoubleArray>) {
        assertEquals("$label 行数不一致", expected.size, actual.size)
        for (r in expected.indices) {
            assertEquals("$label 第 $r 行列数不一致", expected[r].size, actual[r].size)
            for (c in expected[r].indices) {
                val a = java.lang.Double.doubleToRawLongBits(expected[r][c])
                val b = java.lang.Double.doubleToRawLongBits(actual[r][c])
                if (a != b) {
                    throw AssertionError(
                        "$label 第 $r 行第 $c 列不等价（0 ULP 要求）：old=${expected[r][c]} new=${actual[r][c]} " +
                            "bits=$a/$b",
                    )
                }
            }
        }
    }

    private fun assertWindowEquivalent(label: String, old: Capture, new: Capture) {
        assertEquals("$label totalFrames", old.totalFrames, new.totalFrames)
        assertEquals("$label segment", old.segment, new.segment)
        assertEquals(
            "$label 旧窗口行数应为 min(T,250)",
            minOf(old.totalFrames, 250L).toInt(),
            old.bufferRows,
        )
        assertEquals(
            "$label 新窗口行数应为 min(T,160)",
            minOf(new.totalFrames, SlidingWindowBuffer.DEFAULT_HISTORY_FRAMES.toLong()).toInt(),
            new.bufferRows,
        )
        assertTrue("$label 新窗口行数不得超过 160", new.bufferRows <= 160)
        assertEquals("$label 模型窗口必须为 150 行", 150, old.model.size)
        assertEquals("$label 模型窗口必须为 150 行", 150, new.model.size)
        assertExact("$label 原始末150帧", old.tailRaw, new.tailRaw)
        assertExact("$label 特征末150行24维", old.model, new.model)
    }

    /**
     * 同一 raw 分段交替喂旧/新 buffer：段间 reset 与 MotionPipeline 断段复位一致。
     * 旧 buffer 仅存在于测试作为 250 帧参考；新 buffer 使用生产默认 160 帧。
     */
    private fun runDifferential(label: String, segments: List<Array<DoubleArray>>): DifferentialResult {
        val oldBuffer = SlidingWindowBuffer(150, 50, 250)
        val newBuffer = SlidingWindowBuffer() // 生产默认 150/50/160
        assertEquals("生产默认历史应为 160", 160, newBuffer.historyFrames)
        val oldOut = ArrayList<Capture>()
        val newOut = ArrayList<Capture>()
        for ((segIdx, raw) in segments.withIndex()) {
            if (segIdx > 0) {
                oldBuffer.reset()
                newBuffer.reset()
            }
            for (i in raw.indices) {
                val oldRows = oldBuffer.push(raw[i])
                val newRows = newBuffer.push(raw[i])
                assertEquals(
                    "$label seg=$segIdx frame=$i 产窗时刻不一致",
                    oldRows != null,
                    newRows != null,
                )
                if (oldRows != null && newRows != null) {
                    assertEquals(
                        "$label seg=$segIdx frame=$i totalFrames 不一致",
                        oldBuffer.totalFrames,
                        newBuffer.totalFrames,
                    )
                    assertEquals(
                        "$label seg=$segIdx 新 buffer 应保留 min(T,160) 帧",
                        minOf(newBuffer.totalFrames, 160L).toInt(),
                        newBuffer.bufferedRawFrames,
                    )
                    oldOut += capture(extractorOld, segIdx, oldBuffer.totalFrames, oldRows)
                    newOut += capture(extractorNew, segIdx, newBuffer.totalFrames, newRows)
                }
            }
        }
        assertEquals("$label 产窗数量不一致", oldOut.size, newOut.size)
        oldOut.indices.forEach { i -> assertWindowEquivalent("$label window#$i", oldOut[i], newOut[i]) }
        return DifferentialResult(oldOut, newOut)
    }

    private fun syntheticRaw(n: Int, seed: Int = 0): Array<DoubleArray> = Array(n) { i ->
        DoubleArray(10) { c ->
            if (c == 0) {
                20.0 + (i % 80) * 0.25 + sin((i + seed) * 0.01)
            } else {
                sin((i + seed) * 0.071 + c * 0.43) * (c * 1.7 + 2.0) +
                    cos((i + seed) * 0.013 * (c + 1)) * 3.0
            }
        }
    }

    private fun loadJson(name: String): JsonObject {
        val stream = javaClass.classLoader!!.getResourceAsStream(name)
            ?: error("$name 不在测试 classpath 上（应在 app/src/test/resources/）")
        return Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }

    private fun JsonArray.toMatrix(): Array<DoubleArray> = Array(size) { i ->
        val row = this[i].jsonArray
        DoubleArray(row.size) { j ->
            row[j].jsonPrimitive.doubleOrNull ?: error("golden 数值解析失败: row=$i col=$j")
        }
    }

    @Test
    fun `生产默认与最小历史不变量`() {
        assertEquals(150, SlidingWindowBuffer.DEFAULT_WINDOW_SIZE)
        assertEquals(50, SlidingWindowBuffer.DEFAULT_STRIDE)
        assertEquals(160, SlidingWindowBuffer.DEFAULT_HISTORY_FRAMES)
        assertEquals(150, MotionPipeline.WINDOW_SIZE)
        assertEquals(50, MotionPipeline.STRIDE)
        assertEquals(160, MotionPipeline.HISTORY_FRAMES)
        assertEquals(10, FeatureExtractor.DEFAULT_ROLLING_WINDOW)
        assertEquals(100, FeatureExtractor.DEFAULT_SPECTRAL_WINDOW)
        assertEquals(10, FeatureExtractor.DEFAULT_SPECTRAL_STRIDE)
        SlidingWindowBuffer.requireGridCompatible()
        // 新 buffer 在 T=200 时保留 160 行（证明不是旧 250/200 仍生效）。
        val buffer = SlidingWindowBuffer()
        var last: Array<DoubleArray>? = null
        for (i in 0 until 200) {
            val frame = DoubleArray(10).also { it[1] = i.toDouble() }
            val out = buffer.push(frame)
            if (out != null) last = out
        }
        assertEquals(160, buffer.bufferedRawFrames)
        assertEquals(160, last!!.size)
        assertEquals("200 帧后最近 160 帧应为 40..199", 40.0, last!!.first()[1], 0.0)
        assertEquals(199.0, last!!.last()[1], 0.0)
    }

    @Test
    fun `合成数据边界T149到1000与旧250逐位等价且产窗时刻不变`() {
        val sizes = listOf(149, 150, 199, 200, 249, 250, 251, 300, 400, 1000)
        for (n in sizes) {
            val raw = syntheticRaw(n, seed = n)
            val result = runDifferential("n=$n", listOf(raw))
            val expectedWindows = if (n < 150) 0 else 1 + (n - 150) / 50
            assertEquals("n=$n 产窗数量", expectedWindows, result.new.size)
            if (n >= 150) {
                val times = result.new.map { it.totalFrames }
                val expectedTimes = (150..n step 50).map { it.toLong() }
                assertEquals("n=$n 产窗时刻应为 150,200,...", expectedTimes, times)
                val expectedOldSizes = expectedTimes.map { minOf(it, 250L).toInt() }
                val expectedNewSizes = expectedTimes.map { minOf(it, 160L).toInt() }
                assertEquals("n=$n 旧窗口行数", expectedOldSizes, result.old.map { it.bufferRows })
                assertEquals("n=$n 新窗口行数", expectedNewSizes, result.new.map { it.bufferRows })
                assertEquals("n=$n T=150 两版均为 150 行", 150, result.new.first().bufferRows)
                if (n >= 200) {
                    assertEquals("n=$n T=200 旧版 200 行", 200, result.old[1].bufferRows)
                    assertEquals("n=$n T=200 新版 160 行", 160, result.new[1].bufferRows)
                }
            } else {
                assertTrue(result.old.isEmpty() && result.new.isEmpty())
            }
        }
    }

    @Test
    fun `golden_features260与golden_gnss_dropout300逐位等价`() {
        val features = loadJson("golden_features.json")["features"]!!.jsonObject["raw"]!!.jsonArray.toMatrix()
        assertEquals(260, features.size)
        val r1 = runDifferential("golden_features", listOf(features))
        assertEquals(listOf(150L, 200L, 250L), r1.new.map { it.totalFrames })
        assertEquals(listOf(150, 200, 250), r1.old.map { it.bufferRows })
        assertEquals(listOf(150, 160, 160), r1.new.map { it.bufferRows })

        val dropout = loadJson("golden_gnss_dropout.json")["raw"]!!.jsonArray.toMatrix()
        assertEquals(300, dropout.size)
        val r2 = runDifferential("golden_gnss_dropout", listOf(dropout))
        assertEquals(listOf(150L, 200L, 250L, 300L), r2.new.map { it.totalFrames })
        assertEquals(listOf(150, 200, 250, 250), r2.old.map { it.bufferRows })
        assertEquals(listOf(150, 160, 160, 160), r2.new.map { it.bufferRows })
    }

    @Test
    fun `golden_real_session两段270加282逐位等价且不跨段`() {
        val json = loadJson("golden_real_session.json")
        val raw = json["features"]!!.jsonObject["raw"]!!.jsonArray.toMatrix()
        val segmentLengths = json["resampledSegmentLengths"]!!.jsonArray.map {
            it.jsonPrimitive.intOrNull ?: error("resampledSegmentLengths 非整数")
        }
        assertEquals(listOf(270, 282), segmentLengths)
        assertEquals(raw.size, segmentLengths.sum())
        var offset = 0
        val segments = segmentLengths.map { len ->
            raw.copyOfRange(offset, offset + len).also { offset += len }
        }
        val result = runDifferential("golden_real_session", segments)
        assertEquals(6, result.new.size)
        assertEquals(listOf(150L, 200L, 250L, 150L, 200L, 250L), result.new.map { it.totalFrames })
        assertEquals(listOf(0, 0, 0, 1, 1, 1), result.new.map { it.segment })
        assertEquals(listOf(150, 200, 250, 150, 200, 250), result.old.map { it.bufferRows })
        assertEquals(listOf(150, 160, 160, 150, 160, 160), result.new.map { it.bufferRows })
    }

    @Test
    fun `固定seed随机多段边界与旧250逐位等价`() {
        val random = Random(20261226L)
        val lengths = listOf(120, 150, 160, 199, 200, 210, 249, 250, 251, 300, 37, 400)
        val segments = lengths.map { len ->
            Array(len) { DoubleArray(10) { random.nextDouble() * 100.0 - 50.0 } }
        }
        val result = runDifferential("random_multi_segment", segments)
        val expectedCount = lengths.sumOf { if (it < 150) 0 else 1 + (it - 150) / 50 }
        assertEquals(expectedCount, result.new.size)
        assertTrue("应覆盖多段/满窗/未满窗混合", result.new.map { it.segment }.toSet().size >= 8)
        assertTrue("新窗口行数只可能为 150 或 160（产窗至少 T=150）", result.new.all { it.bufferRows == 150 || it.bufferRows == 160 })
    }

    @Test
    fun `StreamingResampler分段后新旧feeder产出的模型窗口逐位等价`() {
        val oldFeeder = SegmentWindowFeeder(
            StreamingResampler(),
            SlidingWindowBuffer(150, 50, 250),
        )
        val newFeeder = SegmentWindowFeeder(
            StreamingResampler(),
            SlidingWindowBuffer(), // 生产默认 160
        )
        val oldOut = ArrayList<Capture>()
        val newOut = ArrayList<Capture>()
        var sampleId = 1
        // 三段：260 帧（产窗150/200/250）、40 帧（不足窗口）、260 帧（产窗150/200/250）；中间 >200ms 断段。
        val starts = listOf(0.0, 7_000.0, 12_000.0)
        val counts = listOf(260, 40, 260)
        for (seg in starts.indices) {
            for (k in 0 until counts[seg]) {
                val t = starts[seg] + k * 20.0
                val values = DoubleArray(10) { c ->
                    sin(sampleId * 0.031 + c * 0.7) * 10.0 + (sampleId % 37) * 0.2
                }
                sampleId++
                val oldFrames = oldFeeder.accept(t, values)
                val newFrames = newFeeder.accept(t, values)
                assertEquals("seg=$seg k=$k resampler 产帧数", oldFrames.size, newFrames.size)
                assertEquals("seg=$seg k=$k segmentIndex", oldFeeder.segmentIndex, newFeeder.segmentIndex)
                for (fi in oldFrames.indices) {
                    val oldRows = oldFeeder.push(oldFrames[fi])
                    val newRows = newFeeder.push(newFrames[fi])
                    assertEquals("seg=$seg k=$k fi=$fi 产窗时刻", oldRows != null, newRows != null)
                    if (oldRows != null && newRows != null) {
                        assertEquals(
                            "feeder totalFrames",
                            oldFeeder.totalFrames,
                            newFeeder.totalFrames,
                        )
                        oldOut += capture(extractorOld, seg, oldFeeder.totalFrames, oldRows)
                        newOut += capture(extractorNew, seg, newFeeder.totalFrames, newRows)
                    }
                }
            }
        }
        assertEquals(6, oldOut.size)
        assertEquals(oldOut.size, newOut.size)
        oldOut.indices.forEach { i -> assertWindowEquivalent("feeder window#$i", oldOut[i], newOut[i]) }
        assertEquals(
            listOf(150L, 200L, 250L, 150L, 200L, 250L),
            newOut.map { it.totalFrames },
        )
        assertEquals(listOf(150, 160, 160, 150, 160, 160), newOut.map { it.bufferRows })
        assertEquals("段间 reset 后 segment 标签应为 0/2", listOf(0, 0, 0, 2, 2, 2), newOut.map { it.segment })
        assertEquals("新 feeder 不应跨段/保留 177 帧", 160, newFeeder.bufferedRawFrames)
    }
}
