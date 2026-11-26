package dev.sample.startupref

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.sentry.okhttp.SentryOkHttpEventListener
import io.sentry.okhttp.SentryOkHttpInterceptor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

private val Context.startupStore by preferencesDataStore(name = "startup_prefs")

/**
 * Localhost server and the HTTP workload.
 *
 * 75 /pair/ calls and 22 /single/ calls. Every response body is closed.
 * The paired client runs two SentryOkHttpEventListener instances (see
 * TwoSentryListeners). The single client runs one. Both keep
 * SentryOkHttpInterceptor. The server answers every request after the ms
 * query parameter. Read timeout is 10s.
 */
object Traffic {
    private const val TAG = "StartupRef"

    @Volatile private var baseUrl: String = ""
    private val serverReady = CountDownLatch(1)
    private val armed = AtomicBoolean(false)
    private val httpFailures = AtomicInteger()

    enum class ListenerPlan { DUP, SINGLE }

    lateinit var client: OkHttpClient
        private set

    private lateinit var singleClient: OkHttpClient
    private lateinit var dupClient: OkHttpClient
    private var plan: ListenerPlan = ListenerPlan.DUP

    fun startServer() {
        Thread(
            {
                try {
                    val server = MockWebServer()
                    server.protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE)
                    server.dispatcher =
                        object : Dispatcher() {
                            override fun dispatch(request: RecordedRequest): MockResponse {
                                val delayMs =
                                    request.requestUrl?.queryParameter("ms")?.toLongOrNull() ?: 0L
                                if (delayMs > 0) Thread.sleep(delayMs.coerceAtMost(2_000))
                                return MockResponse().setResponseCode(200).setBody("ok")
                            }
                        }
                    server.start()
                    baseUrl = server.url("/").toString().trimEnd('/')
                    Log.i(TAG, "REF_SERVER port=${server.port}")
                } catch (t: Throwable) {
                    Log.i(TAG, "REF_SERVER_ERROR ${t.javaClass.simpleName}: ${t.message}")
                } finally {
                    serverReady.countDown()
                }
            },
            "mock-server",
        ).start()
    }

    fun buildClients(listenerPlan: ListenerPlan) {
        plan = listenerPlan
        val dispatcher =
            okhttp3.Dispatcher().apply {
                maxRequests = 256
                maxRequestsPerHost = 256
            }
        // One SentryOkHttpEventListener. The plugin's "already ours" guard sees
        // this class and does not add another wrapper.
        singleClient = baseBuilder(dispatcher).eventListener(SentryOkHttpEventListener()).build()
        // Two SentryOkHttpEventListener instances behind TwoSentryListeners, which
        // is not that class. Guessed: the guard therefore does not collapse them.
        dupClient =
            baseBuilder(dispatcher)
                .eventListenerFactory(EventListener.Factory { TwoSentryListeners() })
                .build()
        client = if (listenerPlan == ListenerPlan.DUP) dupClient else singleClient
    }

    private fun baseBuilder(dispatcher: okhttp3.Dispatcher): OkHttpClient.Builder {
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .protocols(listOf(Protocol.H2_PRIOR_KNOWLEDGE))
            .addInterceptor(SentryOkHttpInterceptor())
            .readTimeout(TrafficConfig.readTimeoutSec, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
    }

    fun eventListenerClass(): String {
        return "single=${listenerClass(singleClient)} dup=${listenerClass(dupClient)} plan=$plan"
    }

    private fun listenerClass(http: OkHttpClient): String {
        return try {
            val probe = http.newCall(Request.Builder().url("http://127.0.0.1/probe").build())
            http.eventListenerFactory.create(probe).javaClass.name
        } catch (t: Throwable) {
            "unavailable:${t.javaClass.simpleName}"
        }
    }

    fun interceptorClasses(): String {
        val names = client.interceptors.map { it.javaClass.name }
        return if (names.isEmpty()) "none" else names.joinToString("|")
    }

    fun startDataStore(context: Context) {
        val app = context.applicationContext
        Thread(
            {
                val session = stringPreferencesKey("session")
                val count = intPreferencesKey("n")
                try {
                    runBlocking {
                        repeat(TrafficConfig.dataStorePairs) { i ->
                            val current = app.startupStore.data.first()[session]
                            app.startupStore.edit { prefs ->
                                prefs[session] = "v$i-${current ?: "none"}"
                                prefs[count] = i
                            }
                        }
                    }
                    Log.i(TAG, "REF_DATASTORE pairs=${TrafficConfig.dataStorePairs}")
                } catch (t: Throwable) {
                    Log.i(TAG, "REF_DATASTORE_ERROR ${t.javaClass.simpleName}: ${t.message}")
                }
            },
            "startup-datastore",
        ).start()
    }

    fun arm(processStartElapsed: Long) {
        if (!armed.compareAndSet(false, true)) return
        Thread(
            {
                val shots = TrafficShape.shots()
                val pairs = shots.count { it.pair }
                val singles = shots.size - pairs
                val pre = shots.count { it.atMs < TrafficConfig.pathShownMs }
                Log.i(
                    TAG,
                    "REF_SHAPE requests=${shots.size} pairs=$pairs singles=$singles " +
                        "pre_requests=$pre post_requests=${shots.size - pre} " +
                        "server_delay_ms=${TrafficConfig.fastServerDelayMs} " +
                        "read_timeout_s=${TrafficConfig.readTimeoutSec} " +
                        "body=closed listenerPlan=$plan",
                )
                var pairIndex = 0
                var singleIndex = 0
                var lateMax = 0L
                var postPairs = 0
                var postSingles = 0
                for (shot in shots) {
                    val target = processStartElapsed + shot.atMs
                    val wait = target - SystemClock.elapsedRealtime()
                    if (wait > 0) Thread.sleep(wait)
                    val late = SystemClock.elapsedRealtime() - target
                    if (late > lateMax) lateMax = late
                    if (shot.pair) {
                        val http = if (plan == ListenerPlan.DUP) dupClient else singleClient
                        enqueue(http, "/pair/$pairIndex?ms=${TrafficConfig.fastServerDelayMs}")
                        pairIndex++
                        if (shot.atMs >= TrafficConfig.pathShownMs) postPairs++
                    } else {
                        enqueue(singleClient, "/single/$singleIndex?ms=${TrafficConfig.fastServerDelayMs}")
                        singleIndex++
                        if (shot.atMs >= TrafficConfig.pathShownMs) postSingles++
                    }
                }
                Log.i(
                    TAG,
                    "REF_SHAPE_DONE pairs=$pairIndex singles=$singleIndex " +
                        "post_pairs=$postPairs post_singles=$postSingles " +
                        "late_max_ms=$lateMax failures=${httpFailures.get()}",
                )
            },
            "http-shape",
        ).start()
    }

    private fun enqueue(http: OkHttpClient, path: String) {
        http.newCall(Request.Builder().url(url(path)).build()).enqueue(callback())
    }

    private fun callback() =
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                val n = httpFailures.incrementAndGet()
                if (n <= 5) {
                    Log.i(TAG, "REF_HTTP_ERROR n=$n ${e.javaClass.simpleName}: ${e.message}")
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        }

    private fun url(path: String): String {
        if (!serverReady.await(5, TimeUnit.SECONDS) || baseUrl.isEmpty()) {
            throw IllegalStateException("mock server unavailable")
        }
        return baseUrl + path
    }
}
