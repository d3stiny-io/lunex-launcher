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
 * Runs Minecraft in the `:game` process. The game can crash or run out of
 * memory, and that must not close the launcher. The process is killed after
 * each run, because a JVM can only be started once per process.
 */
class GameService : Service() {
    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what != MSG_RUN) return super.handleMessage(msg)
            val reply = msg.replyTo ?: return
            val data = msg.data
            val libjvm = data.getString(KEY_LIBJVM).orEmpty()
            val home = data.getString(KEY_HOME).orEmpty()
            val log = data.getString(KEY_LOG).orEmpty()
            val command = data.getString(KEY_COMMAND).orEmpty()
            // Not on the main thread: the game runs until it exits.
            thread(name = "lunex-game") {
                val json = NativeBridge.runGame(libjvm, home, log, command)
                val out = Message.obtain(null, MSG_RESULT)
                out.data = Bundle().apply { putString(KEY_RESULT, json) }
                try {
                    reply.send(out)
                } catch (_: Exception) {
                    // The launcher went away; nothing left to report to.
                }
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
        const val KEY_LOG = "log"
        const val KEY_COMMAND = "command"
        const val KEY_RESULT = "result"
        private const val KILL_DELAY_MS = 500L
    }
}
