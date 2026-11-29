package pro.d3stiny.lunex

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import kotlin.concurrent.thread

/**
 * Starts a Java VM for the "Test Java" check. It runs in the `:jvm` process,
 * which is killed after every test: a JVM can only be started once per
 * process, and a JVM crash must not take the launcher down with it.
 */
class JvmTestService : Service() {
    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what != MSG_RUN) return super.handleMessage(msg)
            val reply = msg.replyTo ?: return
            val data = msg.data
            val libjvm = data.getString(KEY_LIBJVM).orEmpty()
            val home = data.getString(KEY_HOME).orEmpty()
            val logs = data.getString(KEY_LOGS).orEmpty()
            // Not on the main thread: starting a JVM blocks for a while.
            thread(name = "lunex-jvm-test") {
                val json = NativeBridge.javaVersion(libjvm, home, logs)
                val out = Message.obtain(null, MSG_RESULT)
                out.data = Bundle().apply { putString(KEY_RESULT, json) }
                try {
                    reply.send(out)
                } catch (_: Exception) {
                    // The launcher went away; nothing left to report to.
                }
                // A JVM cannot be restarted in this process, so end it.
                Handler(Looper.getMainLooper()).postDelayed(
                    { Process.killProcess(Process.myPid()) },
                    KILL_DELAY_MS,
                )
            }
        }
    }

    private val messenger = Messenger(handler)

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val MSG_RUN = 1
        const val MSG_RESULT = 2
        const val KEY_LIBJVM = "libjvm"
        const val KEY_HOME = "home"
        const val KEY_LOGS = "logs"
        const val KEY_RESULT = "result"
        private const val KILL_DELAY_MS = 500L
    }
}
