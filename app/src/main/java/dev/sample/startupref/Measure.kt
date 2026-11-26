package dev.sample.startupref

import android.util.Log
import io.sentry.Hint
import io.sentry.ILogger
import io.sentry.SentryEnvelope
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.protocol.SentrySpan
import io.sentry.protocol.SentryTransaction
import io.sentry.transport.ITransport
import io.sentry.transport.RateLimiter
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

object PathMark {
    @Volatile var seconds: Double = -1.0
}

object Measure {
    const val TAG = "StartupRef"

    fun installLogger(options: SentryOptions) {
        options.isDebug = true
        options.setLogger(
            object : ILogger {
                override fun log(level: SentryLevel, message: String, vararg args: Any?) {
                    val text = format(message, args)
                    if (text.contains("won't be bound")) {
                        Log.i(TAG, "REF_WONT_BE_BOUND $text")
                    }
                }

                override fun log(level: SentryLevel, message: String, throwable: Throwable?) = Unit

                override fun log(
                    level: SentryLevel,
                    throwable: Throwable?,
                    message: String,
                    vararg args: Any?,
                ) {
                    log(level, message, *args)
                }

                override fun isEnabled(level: SentryLevel?): Boolean = true
            },
        )
    }

    fun summarize(options: SentryOptions, transaction: SentryTransaction) {
        val trace = transaction.contexts.trace
        val op = trace?.operation ?: ""
        val start = transaction.startTimestamp
        val end = transaction.timestamp
        val duration = if (end != null) end - start else -1.0
        val spans = transaction.spans?.toList() ?: emptyList()
        val http = spans.filter { it.op == "http.client" }
        val httpByStatus = http.groupingBy { it.status?.apiName() ?: "none" }.eachCount()
        val origins = http.groupingBy { it.origin ?: "" }.eachCount()
        val path = PathMark.seconds
        val childPre = if (path < 0) -1 else spans.count { it.startTimestamp < path }
        val httpPre = if (path < 0) -1 else http.count { it.startTimestamp < path }
        val open = spans.filter { it.timestamp == null }
        val openStatus = open.groupingBy { it.status?.apiName() ?: "none" }.eachCount()
        val httpDone =
            http.mapNotNull { span ->
                val end = span.timestamp ?: return@mapNotNull null
                end - span.startTimestamp
            }
        val httpStarts = http.map { it.startTimestamp - start }
        val file = spans.count { (it.op ?: "").startsWith("file.") }
        val db = spans.count { (it.op ?: "").startsWith("db") }
        val full = spans.firstOrNull { it.op == "ui.load.full_display" }
        val initial = spans.firstOrNull { it.op == "ui.load.initial_display" }
        val extended = spans.firstOrNull { it.op == "app.start.extended" }
        val onCreate = spans.firstOrNull { it.op == "activity.load" && (it.description ?: "").endsWith(".onCreate") }
        val onStart = spans.firstOrNull { it.op == "activity.load" && (it.description ?: "").endsWith(".onStart") }
        val extendedId = extended?.spanId
        val critical = spans.count { it.op == "critical_path.step" && it.parentSpanId == extendedId }
        val twinDur = durations(spans, "/twin/")
        val hangEnd = endOffsets(start, spans, "/hang/")
        val writerBytes = transactionJsonBytes(options, transaction)
        val ttid = measurementMs(transaction, "time_to_initial_display")
        val ttfd = measurementMs(transaction, "time_to_full_display")
        Log.i(
            TAG,
            buildString {
                append("REF_TX")
                append(" op=").append(op)
                append(" name=").append(transaction.transaction ?: "")
                append(" trace=").append(trace?.traceId ?: "")
                append(" status=").append(trace?.status?.apiName() ?: "none")
                append(" duration_s=").append(fmt(duration))
                append(" spans=").append(spans.size)
                append(" children_pre=").append(num(childPre))
                append(" children_post=").append(num(if (childPre < 0) -1 else spans.size - childPre))
                append(" http=").append(http.size)
                append(" http_pre=").append(num(httpPre))
                append(" http_post=").append(num(if (httpPre < 0) -1 else http.size - httpPre))
                append(" http_open=").append(open.count { it.op == "http.client" })
                append(" spans_open=").append(open.size)
                append(" open_status=").append(openStatus.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" })
                append(" http_status=").append(httpByStatus.entries.joinToString(",") { "${it.key}:${it.value}" })
                append(" http_origin=").append(origins.entries.joinToString(",") { "${it.key}:${it.value}" })
                append(" http_done_s_min=").append(fmt(httpDone.minOrNull() ?: -1.0))
                append(" http_done_s_max=").append(fmt(httpDone.maxOrNull() ?: -1.0))
                append(" http_start_s_min=").append(fmt(httpStarts.minOrNull() ?: -1.0))
                append(" http_start_s_max=").append(fmt(httpStarts.maxOrNull() ?: -1.0))
                append(" http_start_hist=").append(startHist(httpStarts))
                append(" file=").append(file)
                append(" db=").append(db)
                append(" full_display_s=").append(fmt(spanEndOffset(start, full)))
                append(" initial_display_s=").append(fmt(spanEndOffset(start, initial)))
                append(" ttid_ms=").append(ttid)
                append(" ttfd_ms=").append(ttfd)
                append(" extended_s=").append(fmt(spanEndOffset(start, extended)))
                append(" oncreate_ms=").append(fmtMs(onCreate))
                append(" onstart_ms=").append(fmtMs(onStart))
                append(" critical=").append(critical)
                append(" twin_s_min=").append(fmt(twinDur.minOrNull() ?: -1.0))
                append(" twin_s_max=").append(fmt(twinDur.maxOrNull() ?: -1.0))
                append(" hang_end_s_min=").append(fmt(hangEnd.minOrNull() ?: -1.0))
                append(" hang_end_s_max=").append(fmt(hangEnd.maxOrNull() ?: -1.0))
                append(" pair=").append(countPath(spans, "/pair/"))
                append(" single=").append(countPath(spans, "/single/"))
                append(" burst=").append(countPath(spans, "/burst/"))
                append(" hang=").append(countPath(spans, "/hang/"))
                append(" twin=").append(countPath(spans, "/twin/"))
                append(" after=").append(countPath(spans, "/after/"))
                append(" tx_bytes=").append(writerBytes)
                val sample = http.firstOrNull()?.description ?: ""
                append(" http_sample=").append(sample.take(100).replace(' ', '_'))
            },
        )
        logCallShape(start, end, http)
    }

    /**
     * One line per request URL. A call that produced two http.client spans is a
     * pair: the earlier start and the later start, their data keys, status, and
     * end. delta_ms is later start minus earlier start.
     */
    private fun logCallShape(txStart: Double, txEnd: Double?, http: List<SentrySpan>) {
        val groups = http.groupBy { it.description ?: "" }
        val sizes = groups.values.groupingBy { it.size }.eachCount()
        Log.i(
            TAG,
            "REF_CALLS http=${http.size} urls=${groups.size} per_call=" +
                sizes.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" },
        )
        for ((desc, group) in groups) {
            val path = desc.substringAfterLast('/').substringBefore('?').ifEmpty { desc.take(40) }
            if (group.size == 1) {
                val span = group[0]
                Log.i(
                    TAG,
                    "REF_ONE path=$path status=${span.status?.apiName() ?: "none"} " +
                        "end=${endRel(txStart, txEnd, span)} keys=${keys(span)}",
                )
                continue
            }
            val ordered = group.sortedBy { it.startTimestamp }
            val earlier = ordered[0]
            val later = ordered[1]
            val deltaMs = (later.startTimestamp - earlier.startTimestamp) * 1000.0
            val openIs = openSide(txEnd, earlier, later)
            Log.i(
                TAG,
                "REF_PAIR path=$path n=${group.size} delta_ms=${"%.3f".format(deltaMs)} " +
                    "open_is=$openIs " +
                    "earlier_status=${earlier.status?.apiName() ?: "none"} " +
                    "earlier_end=${endRel(txStart, txEnd, earlier)} earlier_keys=${keys(earlier)} " +
                    "later_status=${later.status?.apiName() ?: "none"} " +
                    "later_end=${endRel(txStart, txEnd, later)} later_keys=${keys(later)}",
            )
            if (group.size > 2) {
                ordered.drop(2).forEachIndexed { index, extra ->
                    Log.i(
                        TAG,
                        "REF_PAIR_EXTRA path=$path i=${index + 2} " +
                            "status=${extra.status?.apiName() ?: "none"} " +
                            "end=${endRel(txStart, txEnd, extra)} keys=${keys(extra)}",
                    )
                }
            }
        }
    }

    private fun openSide(txEnd: Double?, earlier: SentrySpan, later: SentrySpan): String {
        val earlierOpen = heldToTransaction(txEnd, earlier)
        val laterOpen = heldToTransaction(txEnd, later)
        return when {
            earlierOpen && laterOpen -> "both"
            earlierOpen -> "earlier"
            laterOpen -> "later"
            else -> "neither"
        }
    }

    private fun heldToTransaction(txEnd: Double?, span: SentrySpan): Boolean {
        val end = span.timestamp ?: return true
        return txEnd != null && kotlin.math.abs(end - txEnd) < 0.002
    }

    private fun keys(span: SentrySpan): String {
        val names = span.data?.keys?.sorted().orEmpty()
        return if (names.isEmpty()) "none" else names.joinToString("|")
    }

    private fun endRel(txStart: Double, txEnd: Double?, span: SentrySpan): String {
        val end = span.timestamp ?: return "none"
        val offset = "%.4f".format(end - txStart)
        val atTx = txEnd != null && kotlin.math.abs(end - txEnd) < 0.002
        return if (atTx) "${offset}_at_tx" else offset
    }

    private fun measurementMs(transaction: SentryTransaction, key: String): String {
        val value = transaction.measurements[key]?.value ?: return "none"
        return value.toString()
    }

    private fun spanEndOffset(txStart: Double, span: SentrySpan?): Double {
        val end = span?.timestamp ?: return -1.0
        return end - txStart
    }

    private fun fmtMs(span: SentrySpan?): String {
        if (span == null) return "none"
        val end = span.timestamp ?: return "none"
        return "%.1f".format((end - span.startTimestamp) * 1000.0)
    }

    private fun fmt(value: Double): String = if (value < 0) "none" else "%.4f".format(value)

    private fun num(value: Int): String = if (value < 0) "none" else value.toString()

    private fun startHist(offsets: List<Double>): String {
        if (offsets.isEmpty()) return "none"
        val labels = listOf("lt1", "1to2", "2to2.55", "2.55to3", "3to5", "5to7.5", "gt7.5")
        val counts = IntArray(labels.size)
        for (offset in offsets) {
            val index =
                when {
                    offset < 1.0 -> 0
                    offset < 2.0 -> 1
                    offset < 2.55 -> 2
                    offset < 3.0 -> 3
                    offset < 5.0 -> 4
                    offset < 7.5 -> 5
                    else -> 6
                }
            counts[index]++
        }
        return labels.indices.joinToString(",") { "${labels[it]}:${counts[it]}" }
    }

    private fun countPath(spans: List<SentrySpan>, needle: String): Int {
        return spans.count { (it.description ?: "").contains(needle) }
    }

    private fun durations(spans: List<SentrySpan>, needle: String): List<Double> {
        return spans.mapNotNull { span ->
            if (!(span.description ?: "").contains(needle)) return@mapNotNull null
            val end = span.timestamp ?: return@mapNotNull null
            end - span.startTimestamp
        }
    }

    private fun endOffsets(txStart: Double, spans: List<SentrySpan>, needle: String): List<Double> {
        return spans.mapNotNull { span ->
            if (!(span.description ?: "").contains(needle)) return@mapNotNull null
            val end = span.timestamp ?: return@mapNotNull null
            end - txStart
        }
    }

    private fun transactionJsonBytes(options: SentryOptions, transaction: SentryTransaction): Int {
        return try {
            val writer = java.io.StringWriter()
            options.serializer.serialize(transaction, writer)
            writer.toString().toByteArray(Charsets.UTF_8).size
        } catch (t: Throwable) {
            -1
        }
    }

    private fun format(message: String, args: Array<out Any?>): String {
        if (args.isEmpty()) return message
        return try {
            String.format(message, *args)
        } catch (t: Throwable) {
            message
        }
    }
}

class MeasuringTransport(
    private val options: SentryOptions,
    private val delegate: ITransport,
) : ITransport {
    override fun send(envelope: SentryEnvelope, hint: Hint) {
        val envelopeBytes =
            try {
                val out = ByteArrayOutputStream()
                options.serializer.serialize(envelope, out)
                out.size()
            } catch (t: Throwable) {
                -1
            }
        envelope.items.forEach { item ->
            val bytes = item.data
            val type = item.header.type.itemType
            if (type != "transaction") {
                Log.i(Measure.TAG, "REF_ENV type=$type item_bytes=${bytes.size} envelope_bytes=$envelopeBytes")
                return@forEach
            }
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            val trace = json.optJSONObject("contexts")?.optJSONObject("trace")
            Log.i(
                Measure.TAG,
                "REF_ENV op=${trace?.optString("op")} trace=${trace?.optString("trace_id")} item_bytes=${bytes.size} envelope_bytes=$envelopeBytes",
            )
        }
        delegate.send(envelope, hint)
    }

    override fun flush(timeoutMillis: Long) {
        delegate.flush(timeoutMillis)
    }

    override fun getRateLimiter(): RateLimiter? = delegate.rateLimiter

    override fun close(isRestarting: Boolean) {
        delegate.close(isRestarting)
    }

    override fun close() {
        close(false)
    }
}
