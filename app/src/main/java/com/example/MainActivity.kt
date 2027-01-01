package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.core.configureAppCheck
import com.example.ui.StudioScreen
import com.example.ui.theme.MeshForgeTheme
import com.example.ui.theme.StudioVoid

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or Firebase operations.
        configureAppCheck(this, intent)

        // STEP 2: Enable full edge-to-edge dark studio bars.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        // STEP 3: Render MeshForge 3D Studio UI.
        setContent {
            MeshForgeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = StudioVoid
                ) {
                    StudioScreen()
                }
            }
        }
    }
}
