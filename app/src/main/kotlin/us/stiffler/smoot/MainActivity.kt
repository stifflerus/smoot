package us.stiffler.smoot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import us.stiffler.smoot.ui.HelpScreen
import us.stiffler.smoot.ui.SettingsScreen
import us.stiffler.smoot.ui.UnitsScreen
import us.stiffler.smoot.ui.SmootTheme
import us.stiffler.smoot.ui.VariablesScreen

class MainActivity : ComponentActivity() {
    private val vm: UnitsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm.settings.phoneCountry = resources.configuration.locales[0].country
        setContent {
            SmootTheme {
                var showSettings by rememberSaveable { mutableStateOf(false) }
                var showHelp by rememberSaveable { mutableStateOf(false) }
                var showVariables by rememberSaveable { mutableStateOf(false) }
                if (showSettings) {
                    BackHandler { showSettings = false }
                    SettingsScreen(
                        vm.settings,
                        onBack = { showSettings = false },
                        status = vm.status,
                        currencyRefresh = vm.currencyRefresh,
                        onRefreshCurrency = vm::refreshCurrency,
                    )
                } else if (showHelp) {
                    BackHandler { showHelp = false }
                    HelpScreen(
                        onBack = { showHelp = false },
                        onTry = { have, want -> vm.tryExample(have, want); showHelp = false },
                    )
                } else if (showVariables) {
                    VariablesScreen(vm, onBack = { showVariables = false })
                } else {
                    UnitsScreen(
                        vm,
                        onOpenSettings = { showSettings = true },
                        onOpenHelp = { showHelp = true },
                        onOpenVariables = { showVariables = true },
                    )
                }
            }
        }
    }
}
