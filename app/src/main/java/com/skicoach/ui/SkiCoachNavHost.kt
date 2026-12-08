package com.skicoach.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.skicoach.data.Technique

private fun analysisRoute(technique: Technique, path: String): String =
    "analysis/${technique.name}/${Uri.encode(path)}"

@Composable
fun SkiCoachNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onRecord = { technique -> navController.navigate("camera/${technique.name}") },
                onImported = { technique, path ->
                    navController.navigate(analysisRoute(technique, path))
                },
                onSample = { path ->
                    navController.navigate(analysisRoute(Technique.SKATE_V2, path))
                },
                onOpenSession = { id -> navController.navigate("result/$id") },
                onOpenHistory = { navController.navigate("history") },
                onOpenSettings = { navController.navigate("settings") },
            )
        }

        composable(
            route = "camera/{technique}",
            arguments = listOf(navArgument("technique") { type = NavType.StringType }),
        ) { entry ->
            val name = entry.arguments?.getString("technique")
            val technique = runCatching { Technique.valueOf(name.orEmpty()) }
                .getOrDefault(Technique.CLASSIC_DIAGONAL)
            CameraScreen(
                technique = technique,
                onBack = { navController.popBackStack() },
                onRecorded = { path ->
                    navController.navigate(analysisRoute(technique, path)) {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "analysis/{technique}/{path}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            val name = entry.arguments?.getString("technique")
            val technique = runCatching { Technique.valueOf(name.orEmpty()) }
                .getOrDefault(Technique.CLASSIC_DIAGONAL)
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            AnalysisScreen(
                videoPath = path,
                technique = technique,
                onBack = { navController.popBackStack() },
                onDone = { id ->
                    navController.navigate("result/$id") {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "result/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            ResultScreen(
                sessionId = entry.arguments?.getString("id").orEmpty(),
                onBack = { navController.popBackStack() },
                onHome = { navController.popBackStack("home", inclusive = false) },
            )
        }

        composable("history") {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                onOpenSession = { id -> navController.navigate("result/$id") },
            )
        }

        composable("settings") {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
