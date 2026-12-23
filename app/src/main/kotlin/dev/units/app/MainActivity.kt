package dev.units.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dev.units.app.ui.UnitsScreen
import dev.units.app.ui.UnitsTheme

class MainActivity : ComponentActivity() {
    private val vm: UnitsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UnitsTheme {
                UnitsScreen(vm)
            }
        }
    }
}
