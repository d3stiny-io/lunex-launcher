package pro.d3stiny.lunex

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

data class JvmTestState(
    val running: Boolean = false,
    val runtime: String? = null,
    val message: String? = null,
    val error: String? = null,
)

/** Runs the Java start test in the `:jvm` process and reports what happened. */
object JvmTester {
    private const val TIMEOUT_MS = 60_000L
    private const val LOG_LINES = 12

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(JvmTestState())
    val state: StateFlow<JvmTestState> = _state.asStateFlow()

    private var connection: ServiceConnection? = null
    private var finished = false
    private var logDir: File? = null

    /** Call on the main thread. Does nothing while a test is running. */
    fun run(context: Context, runtime: JavaRuntime) {
        if (_state.value.running) return
        val app = context.applicationContext
        val logs = File(app.filesDir, "jvm-test").apply {
            deleteRecursively()
            mkdirs()
        }
        logDir = logs
        finished = false
        _state.value = JvmTestState(
            running = true,
            runtime = "Java ${runtime.major}",
            message = "Starting Java…",
        )

        val timeout = Runnable {
            finish(app, error = "Java did not answer within 60 seconds. It may be stuck.")
        }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val replyHandler = object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        if (msg.what != JvmTestService.MSG_RESULT) return
                        main.removeCallbacks(timeout)
                        val json = msg.data.getString(JvmTestService.KEY_RESULT).orEmpty()
                        report(app, json)
                    }
                }
                val out = Message.obtain(null, JvmTestService.MSG_RUN)
                out.replyTo = Messenger(replyHandler)
                out.data = Bundle().apply {
                    putString(JvmTestService.KEY_LIBJVM, runtime.jvmLib)
                    putString(JvmTestService.KEY_HOME, runtime.dir)
                    putString(JvmTestService.KEY_LOGS, logs.absolutePath)
                }
                try {
                    Messenger(binder).send(out)
                } catch (e: Exception) {
                    main.removeCallbacks(timeout)
                    finish(app, error = "Could not reach the Java test process: ${e.message}")
                }
            }

            // The process died before it answered: a crash, not a Java error.
            override fun onServiceDisconnected(name: ComponentName) {
                if (finished) return
                main.removeCallbacks(timeout)
                finish(app, error = "Java crashed the test process." + crashLog())
            }

            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
        }
        connection = conn
        main.postDelayed(timeout, TIMEOUT_MS)
        val bound = app.bindService(
            Intent(app, JvmTestService::class.java),
            conn,
            Context.BIND_AUTO_CREATE,
        )
        if (!bound) {
            main.removeCallbacks(timeout)
            finish(app, error = "Could not start the Java test process.")
        }
    }

    private fun report(app: Context, json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull()
        when {
            o == null -> finish(app, error = "Unreadable answer from the Java test.")
            o.has("version") -> finish(app, message = "Java started. java.version = ${o.getString("version")}")
            else -> finish(app, error = o.optString("error", "Java failed to start."))
        }
    }

    private fun finish(app: Context, message: String? = null, error: String? = null) {
        if (finished) return
        finished = true
        connection?.let { runCatching { app.unbindService(it) } }
        connection = null
        _state.update { it.copy(running = false, message = message, error = error) }
    }

    /** The JVM's own crash report, when it managed to write one. */
    private fun crashLog(): String {
        val file = File(logDir ?: return "", "hs_err.log")
        if (!file.isFile) return " No crash report was written."
        val lines = runCatching { file.useLines { it.take(LOG_LINES).toList() } }
            .getOrDefault(emptyList())
        return "\n" + lines.joinToString("\n")
    }
}
