package pro.d3stiny.lunex.ui

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private val mainThread = Handler(Looper.getMainLooper())

/**
 * Opens an OpenGL ES 3 surface, clears it to blue and reports the GPU. The
 * game will draw on this same kind of surface, so this shows whether the
 * phone's graphics path works at all.
 */
@Composable
fun GraphicsCheck(onClose: () -> Unit) {
    var report by remember { mutableStateOf("Starting OpenGL ES 3…") }
    val views = remember { arrayOfNulls<GLSurfaceView>(1) }

    DisposableEffect(Unit) {
        onDispose { views[0]?.onPause() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                GLSurfaceView(context).apply {
                    setEGLContextClientVersion(3)
                    setRenderer(CheckRenderer { text -> mainThread.post { report = text } })
                    views[0] = this
                    onResume()
                }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(12.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            Text(report, style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.TextButton(onClick = onClose) {
                Text("Close graphics check")
            }
        }
    }
}

private class CheckRenderer(private val onReport: (String) -> Unit) : GLSurfaceView.Renderer {
    private var reported = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (reported) return
        reported = true
        val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty()
            .split(' ')
            .count { it.isNotBlank() }
        onReport(
            listOf(
                "OpenGL ES: ${GLES20.glGetString(GLES20.GL_VERSION)}",
                "GPU: ${GLES20.glGetString(GLES20.GL_RENDERER)}",
                "Vendor: ${GLES20.glGetString(GLES20.GL_VENDOR)}",
                "Extensions: $extensions",
                "A blue screen means the graphics path works.",
            ).joinToString("\n"),
        )
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClearColor(0.1f, 0.4f, 0.8f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }
}
