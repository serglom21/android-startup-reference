package dev.sample.startupref

/**
 * Knobs for one cold start.
 *
 * The HTTP schedule is [TrafficShape]: 75 paired requests and 22 single
 * requests, issued from 0.6s to 6.7s. The Path is at 2.55s.
 *
 * [readTimeoutSec] is OkHttp's usual 10s default, set explicitly. The open
 * spans in the target trace are not produced by a 60s read timeout.
 *
 * [fastServerDelayMs] is chosen so a request that does finish lands near 0.3s.
 * That delay is not something the trace recorded. It is a guess.
 */
object TrafficConfig {
    const val pathShownMs = 2_550L
    const val readTimeoutSec = 10L
    const val fastServerDelayMs = 200L
    const val onCreateTargetMs = 100L
    const val onStartTargetMs = 30L
    // 900 ms from process start drew at 1.19 s. 600 ms leaves room for the
    // first layout after the hold releases.
    const val firstFrameHoldMs = 600L
    const val dataStorePairs = 6
    const val processHoldMs = 42_000L
}
