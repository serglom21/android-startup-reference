package dev.sample.startupref

import android.util.Log
import io.sentry.okhttp.SentryOkHttpEventListener
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One manually created [SentryOkHttpEventListener], forwarded from a class that
 * is not itself a SentryOkHttpEventListener.
 *
 * The OkHttp Gradle plugin wraps this composite, because the composite is not
 * a SentryOkHttpEventListener. That wrapper is the second listener on the call.
 * SentryOkHttpEventListener.canCreateEventSpan skips its own span only when the
 * listener it wraps is already a SentryOkHttpEventListener. It sees this
 * composite, so it does not skip.
 *
 * A smoke run that also put a second manual SentryOkHttpEventListener inside
 * this composite produced three http.client spans per /pair/ call (two open,
 * one finished). That is why this class holds one manual listener. The plugin
 * wrapper is the other one. Guessed until a two-span smoke confirms it.
 */
class TwoSentryListeners : EventListener() {
    private val manual = SentryOkHttpEventListener()

    init {
        if (logged.compareAndSet(false, true)) {
            Log.i(
                Measure.TAG,
                "REF_DUP composite=TwoSentryListeners manual=io.sentry.okhttp.SentryOkHttpEventListener " +
                    "second=plugin_wrapper_expected mechanism=guessed",
            )
        }
    }

    override fun callStart(call: Call) {
        manual.callStart(call)
    }

    override fun proxySelectStart(call: Call, url: okhttp3.HttpUrl) {
        manual.proxySelectStart(call, url)
    }

    override fun proxySelectEnd(call: Call, url: okhttp3.HttpUrl, proxies: List<Proxy>) {
        manual.proxySelectEnd(call, url, proxies)
    }

    override fun dnsStart(call: Call, domainName: String) {
        manual.dnsStart(call, domainName)
    }

    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
        manual.dnsEnd(call, domainName, inetAddressList)
    }

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        manual.connectStart(call, inetSocketAddress, proxy)
    }

    override fun secureConnectStart(call: Call) {
        manual.secureConnectStart(call)
    }

    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        manual.secureConnectEnd(call, handshake)
    }

    override fun connectEnd(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?,
    ) {
        manual.connectEnd(call, inetSocketAddress, proxy, protocol)
    }

    override fun connectFailed(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?,
        ioe: IOException,
    ) {
        manual.connectFailed(call, inetSocketAddress, proxy, protocol, ioe)
    }

    override fun connectionAcquired(call: Call, connection: Connection) {
        manual.connectionAcquired(call, connection)
    }

    override fun connectionReleased(call: Call, connection: Connection) {
        manual.connectionReleased(call, connection)
    }

    override fun requestHeadersStart(call: Call) {
        manual.requestHeadersStart(call)
    }

    override fun requestHeadersEnd(call: Call, request: Request) {
        manual.requestHeadersEnd(call, request)
    }

    override fun requestBodyStart(call: Call) {
        manual.requestBodyStart(call)
    }

    override fun requestBodyEnd(call: Call, byteCount: Long) {
        manual.requestBodyEnd(call, byteCount)
    }

    override fun requestFailed(call: Call, ioe: IOException) {
        manual.requestFailed(call, ioe)
    }

    override fun responseHeadersStart(call: Call) {
        manual.responseHeadersStart(call)
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        manual.responseHeadersEnd(call, response)
    }

    override fun responseBodyStart(call: Call) {
        manual.responseBodyStart(call)
    }

    override fun responseBodyEnd(call: Call, byteCount: Long) {
        manual.responseBodyEnd(call, byteCount)
    }

    override fun responseFailed(call: Call, ioe: IOException) {
        manual.responseFailed(call, ioe)
    }

    override fun callEnd(call: Call) {
        manual.callEnd(call)
    }

    override fun callFailed(call: Call, ioe: IOException) {
        manual.callFailed(call, ioe)
    }

    override fun canceled(call: Call) {
        manual.canceled(call)
    }

    override fun satisfactionFailure(call: Call, response: Response) {
        manual.satisfactionFailure(call, response)
    }

    override fun cacheHit(call: Call, response: Response) {
        manual.cacheHit(call, response)
    }

    override fun cacheMiss(call: Call) {
        manual.cacheMiss(call)
    }

    override fun cacheConditionalHit(call: Call, cachedResponse: Response) {
        manual.cacheConditionalHit(call, cachedResponse)
    }

    private companion object {
        val logged = AtomicBoolean(false)
    }
}
