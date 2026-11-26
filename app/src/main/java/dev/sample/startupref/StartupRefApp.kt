package dev.sample.startupref

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import io.sentry.AsyncHttpTransportFactory
import io.sentry.Sentry
import io.sentry.SpanStatus
import io.sentry.TransactionOptions
import io.sentry.android.core.SentryAndroid
import io.sentry.android.core.SentryAndroidOptions
import io.sentry.android.fragment.FragmentLifecycleIntegration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import io.sentry.SentryDateProvider
import java.util.concurrent.atomic.AtomicBoolean

class StartupRefApp : Application() {
    private val processStart = Process.getStartElapsedRealtime()
    private val initStatus = MutableStateFlow("pending")
    private val pathOnce = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile var mode: RunMode.Selection = RunMode.Selection(RunMode.BEFORE, "unset")
    @Volatile var startupTx: io.sentry.ITransaction? = null
    private lateinit var dates: SentryDateProvider

    override fun onCreate() {
        super.onCreate()
        mode = RunMode.read(this)
        TrafficMix.read(this)
        Traffic.startServer()
        SentryAndroid.init(this) { options -> configure(options) }
        Sentry.extendAppStart()
        if (mode.name == RunMode.AFTER) {
            startAppStartup()
        }
        criticalPathSteps()
        val listenerPlan =
            if (mode.name == RunMode.CONTROL_SINGLE_LISTENER) {
                Traffic.ListenerPlan.SINGLE
            } else {
                Traffic.ListenerPlan.DUP
            }
        Traffic.buildClients(listenerPlan)
        Traffic.arm(processStart)
        logOptions()
        Traffic.startDataStore(this)
        armPath()
        armHold()
    }

    private fun configure(options: SentryAndroidOptions) {
        dates = options.dateProvider
        val dsn = BuildConfig.SENTRY_DSN
        if (dsn.isNotEmpty()) options.dsn = dsn
        options.environment = "debug"
        options.release = "android-startup-reference@${BuildConfig.VERSION_NAME}"
        options.setTag("mode", mode.name)
        options.isEnableNdk = false
        options.tracesSampleRate = 1.0
        options.isEnableStandaloneAppStartTracing = true
        options.isEnableTimeToFullDisplayTracing = true
        options.sessionReplay.sessionSampleRate = 0.0
        options.sessionReplay.onErrorSampleRate = 0.0
        options.addIntegration(FragmentLifecycleIntegration(this, true, false))
        Measure.installLogger(options)
        options.setBeforeSendTransaction { transaction, _ ->
            Measure.summarize(options, transaction)
            transaction
        }
        options.setTransportFactory { opts, details ->
            MeasuringTransport(opts, AsyncHttpTransportFactory().create(opts, details))
        }
    }

    /** Mode after only. Binds app.startup so ui.load is not the scope transaction. */
    private fun startAppStartup() {
        val extended = Sentry.getExtendedAppStartSpan() ?: return
        val baggage = extended.toBaggageHeader(null)?.value
        val ctx =
            Sentry.continueTrace(
                extended.toSentryTrace().value,
                if (baggage == null) null else listOf(baggage),
            ) ?: return
        ctx.name = "App Startup"
        ctx.operation = "app.startup"
        startupTx =
            Sentry.startTransaction(
                ctx,
                TransactionOptions().apply {
                    isBindToScope = true
                    deadlineTimeout = 30_000L
                },
            )
        Log.i(
            Measure.TAG,
            "REF_APP_STARTUP bind=true trace=${startupTx?.spanContext?.traceId} span=${startupTx?.spanContext?.spanId}",
        )
    }

    private fun criticalPathSteps() {
        val parent = Sentry.getExtendedAppStartSpan()
        if (parent == null) {
            Log.i(Measure.TAG, "REF_CRITICAL_PATH created=0")
            return
        }
        var created = 0
        repeat(3) {
            val child = parent.startChild("critical_path.step", "critical_path.step")
            if (child.javaClass.name != "io.sentry.NoOpSpan") {
                created++
                child.finish(SpanStatus.OK)
            }
        }
        Log.i(Measure.TAG, "REF_CRITICAL_PATH created=$created")
    }

    private fun logOptions() {
        val options = Sentry.getCurrentScopes().options
        val android = options as? SentryAndroidOptions
        val navOnClasspath =
            try {
                Class.forName("io.sentry.android.navigation.SentryNavigationListener")
                true
            } catch (t: ClassNotFoundException) {
                false
            }
        val bind = if (mode.name == RunMode.AFTER) "true" else "none"
        Log.i(
            Measure.TAG,
            buildString {
                append("REF_OPTIONS")
                append(" pid=").append(Process.myPid())
                append(" sdk=").append(BuildConfig.SENTRY_SDK)
                append(" sdk_resolved=").append(options.sdkVersion?.version ?: "none")
                append(" plugin=").append(BuildConfig.SENTRY_PLUGIN)
                append(" ttfd=").append(options.isEnableTimeToFullDisplayTracing)
                append(" standalone=").append(android?.isEnableStandaloneAppStartTracing)
                append(" tracesSampleRate=").append(options.tracesSampleRate)
                append(" deadlineTimeout=").append(options.deadlineTimeout)
                append(" idleTimeout=").append(options.idleTimeout)
                append(" maxSpans=").append(options.maxSpans)
                append(" fileIo=").append(BuildConfig.FILE_IO_ENABLED)
                append(" okhttpFeature=true")
                append(" databaseFeature=false")
                append(" composeFeature=false")
                append(" eventListener=").append(Traffic.eventListenerClass())
                append(" interceptors=").append(Traffic.interceptorClasses())
                append(" httpMechanism=").append(
                    if (mode.name == RunMode.CONTROL_SINGLE_LISTENER) {
                        "single_sentry_listener_bodies_closed"
                    } else {
                        "two_sentry_listeners_bodies_closed"
                    },
                )
                append(" bindToScope=").append(bind)
                append(" userInteraction=").append(options.isEnableUserInteractionTracing)
                append(" navigation=").append(navOnClasspath)
                append(" fragmentTracing=false")
                append(" ndk=").append(android?.isEnableNdk)
                append(" sdkDebug=").append(options.isDebug)
                append(" replaySession=").append(options.sessionReplay.sessionSampleRate)
                append(" autoSession=").append(options.isEnableAutoSessionTracking)
                append(" mode=").append(mode.name)
                append(" modeSource=").append(mode.source)
                append(" n=").append(TrafficMix.prePathRequests)
                append(" post=").append(TrafficMix.postPathRequests?.toString() ?: "rate")
                append(" preShare=").append(TrafficMix.preShare())
                append(" mixSource=").append(TrafficMix.source)
                append(" mixIgnored=true")
                append(" pathMs=").append(TrafficConfig.pathShownMs)
                append(" firstFrameHoldMs=").append(TrafficConfig.firstFrameHoldMs)
                append(" fastDelayMs=").append(TrafficConfig.fastServerDelayMs)
                append(" readTimeoutSec=").append(TrafficConfig.readTimeoutSec)
                append(" okhttpMaxPerHost=256")
                append(" protocol=h2_prior_knowledge")
                append(" retryOnConnectionFailure=false")
                append(" dsnSet=").append(BuildConfig.SENTRY_DSN.isNotEmpty())
                append(" buildType=debug")
                append(" minify=false")
            },
        )
    }

    private fun armPath() {
        scope.launch {
            initStatus.first { it == "ready" }
            onPath()
        }
        scope.launch {
            val wait = processStart + TrafficConfig.pathShownMs - SystemClock.elapsedRealtime()
            Log.i(Measure.TAG, "REF_INIT_WAIT ms=$wait")
            if (wait > 0) delay(wait)
            initStatus.value = "ready"
        }
    }

    private fun onPath() {
        if (!pathOnce.compareAndSet(false, true)) return
        val elapsed = SystemClock.elapsedRealtime() - processStart
        PathMark.seconds = dates.now().nanoTimestamp() / 1_000_000_000.0
        Log.i(Measure.TAG, "REF_PATH elapsed_ms=$elapsed thread=${Thread.currentThread().name}")
        Handler(Looper.getMainLooper()).post { PathUi.markShown() }
        Sentry.reportFullyDisplayed()
        if (mode.name == RunMode.AFTER) {
            startupTx?.finish(SpanStatus.OK)
            Log.i(Measure.TAG, "REF_APP_STARTUP_FINISH status=${startupTx?.status?.apiName()}")
        }
        Sentry.finishExtendedAppStart()
        Log.i(
            Measure.TAG,
            "REF_EXTENDED_FINISH elapsed_ms=${SystemClock.elapsedRealtime() - processStart}",
        )
    }

    private fun armHold() {
        Thread(
            {
                val wait = processStart + TrafficConfig.processHoldMs - SystemClock.elapsedRealtime()
                if (wait > 0) Thread.sleep(wait)
                Sentry.flush(15_000)
                Log.i(
                    Measure.TAG,
                    "REF_DONE mode=${mode.name} pid=${Process.myPid()} elapsed_ms=${SystemClock.elapsedRealtime() - processStart}",
                )
            },
            "startup-hold",
        ).start()
    }
}
