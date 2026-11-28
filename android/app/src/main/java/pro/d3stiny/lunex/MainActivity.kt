package pro.d3stiny.lunex

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pro.d3stiny.lunex.ui.LunexTheme
import pro.d3stiny.lunex.ui.WelcomeScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LunexTheme {
                WelcomeScreen()
            }
        }
    }
}
