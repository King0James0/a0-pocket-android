package io.github.king0james0.a0pocket.ui.navigation

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.main.MainScaffold
import io.github.king0james0.a0pocket.ui.settings.LiteModelScreen
import io.github.king0james0.a0pocket.ui.setup.AgreementScreen
import io.github.king0james0.a0pocket.ui.setup.ChooseScreen
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import io.github.king0james0.a0pocket.ui.setup.PairScreen
import io.github.king0james0.a0pocket.ui.setup.PathScreen
import io.github.king0james0.a0pocket.ui.setup.WelcomeScreen

private const val ROUTE_CHOOSE = "choose"
private const val ROUTE_SERVER = "server"
private const val ROUTE_SCAN = "pair/scan"
private const val ROUTE_TYPE = "pair/type"
private const val ROUTE_MODEL = "model"
private const val ROUTE_MAIN = "main"

/**
 * L4, L11, L12: a phone with nothing set up starts on Screen 1 (two paths), then the path's explanation, the
 * agreement (once per text version), then the path's setup. A set-up phone whose agreement is older than the
 * text (the update from 0.2.1, or a changed text) sees the agreement first; its pairing stays (house rule 33).
 */
@Composable
fun A0PocketNavHost() {
    val navController = rememberNavController()
    val activity = LocalContext.current as? Activity
    val startDestination = remember {
        when {
            !ConfigManager.isConfigured() -> ROUTE_CHOOSE
            ConfigManager.agreedVersion < FirstStartText.VERSION -> "agree/main"
            else -> ROUTE_MAIN
        }
    }
    val toMain = { navController.fresh(ROUTE_MAIN) }
    val lite = { ConfigManager.liteMode = true; navController.navigate(ROUTE_MODEL) }
    val agreed = { ConfigManager.agreedVersion >= FirstStartText.VERSION }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(ROUTE_CHOOSE) {
            ChooseScreen(onLite = { navController.navigate("about/lite") }, onServer = { navController.navigate("about/server") })
        }
        composable("about/lite") { PathScreen(lite = true, onNext = { if (agreed()) lite() else navController.navigate("agree/lite") }) }
        composable("about/server") {
            PathScreen(lite = false, onNext = { navController.navigate(if (agreed()) ROUTE_SERVER else "agree/server") })
        }
        composable("agree/{next}") { entry ->
            val next = entry.arguments?.getString("next")
            AgreementScreen(
                onAgree = {
                    ConfigManager.agree(FirstStartText.VERSION)
                    when (next) {
                        "lite" -> lite()
                        "server" -> navController.navigate(ROUTE_SERVER)
                        else -> toMain()
                    }
                },
                onNotNow = { if (next == "main") activity?.finish() else navController.fresh(ROUTE_CHOOSE) },
            )
        }
        composable(ROUTE_SERVER) { WelcomeScreen(onScan = { navController.navigate(ROUTE_SCAN) }, onType = { navController.navigate(ROUTE_TYPE) }) }
        composable(ROUTE_SCAN) { PairScreen(scan = true, onPaired = { ConfigManager.liteMode = false; toMain() }) }
        composable(ROUTE_TYPE) { PairScreen(scan = false, onPaired = { ConfigManager.liteMode = false; toMain() }) }
        composable(ROUTE_MODEL) { LiteModelScreen(onBack = toMain) }                // L4: then L5's page
        composable(ROUTE_MAIN) {
            MainScaffold(
                onForgotten = { navController.fresh(ROUTE_CHOOSE) },
                onSetup = { toLite -> navController.navigate(if (toLite) "about/lite" else "about/server") },
                onSwitched = toMain,
            )
        }
    }
}

/** [route] alone on the back stack: a back press from it leaves the app. */
private fun NavHostController.fresh(route: String) = navigate(route) { popUpTo(graph.id) { inclusive = true } }
