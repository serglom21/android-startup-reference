package dev.sample.startupref

import android.content.Context
import java.io.File

/**
 * files/mix is still read and logged. The HTTP schedule is [TrafficShape]
 * and does not use these counts. A leftover mix file cannot change the run.
 */
object TrafficMix {
    @Volatile var prePathRequests: Int = 0
    @Volatile var postPathRequests: Int? = null
    @Volatile var source: String = "unused"

    fun read(context: Context) {
        val file = File(context.filesDir, "mix")
        val text = if (file.exists()) file.readText().trim() else ""
        if (text.isEmpty()) {
            prePathRequests = 0
            postPathRequests = null
            source = "unused"
            return
        }
        val pre = Regex("""pre=(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val post = Regex("""post=(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        require(pre != null && post != null && pre >= 0 && post >= 0) {
            "files/mix must be 'pre=<int> post=<int>', was '$text'"
        }
        prePathRequests = pre
        postPathRequests = post
        source = "file"
    }

    fun preShare(): String {
        if (source == "unused") return "unused"
        val post = postPathRequests ?: return "reference"
        val total = prePathRequests + post
        if (total == 0) return "0"
        return "%.3f".format(prePathRequests.toDouble() / total)
    }
}
