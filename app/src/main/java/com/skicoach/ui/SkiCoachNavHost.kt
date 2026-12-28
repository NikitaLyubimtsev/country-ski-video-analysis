package com.skicoach.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.skicoach.analysis.AthleteSeed
import com.skicoach.analysis.BBox
import com.skicoach.SkiCoachApp
import com.skicoach.data.CameraView
import com.skicoach.data.MultiViewCapture
import com.skicoach.data.Technique
import java.util.Locale

private fun trimRoute(technique: Technique, view: CameraView, path: String): String =
    "trim/${technique.name}/${view.name}/${Uri.encode(path)}"

private fun selectRoute(technique: Technique, view: CameraView, path: String): String =
    "select/${technique.name}/${view.name}/${Uri.encode(path)}"

private fun analysisRoute(
    technique: Technique,
    view: CameraView,
    path: String,
    seed: AthleteSeed?,
): String {
    val seedValue = encodeSeed(seed)
    return "analysis/${technique.name}/${Uri.encode(path)}?seed=${Uri.encode(seedValue)}&view=${view.name}"
}

private fun encodeSeed(seed: AthleteSeed?): String {
    if (seed == null) return "-"
    return String.format(
        Locale.US,
        "%d,%.4f,%.4f,%.4f,%.4f",
        seed.tMs,
        seed.bbox.left,
        seed.bbox.top,
        seed.bbox.right,
        seed.bbox.bottom,
    )
}

private fun decodeSeed(value: String?): AthleteSeed? {
    if (value.isNullOrBlank() || value == "-") return null
    val parts = value.split(",")
    if (parts.size != 5) return null
    return runCatching {
        AthleteSeed(
            tMs = parts[0].toLong(),
            bbox = BBox(
                left = parts[1].toFloat(),
                top = parts[2].toFloat(),
                right = parts[3].toFloat(),
                bottom = parts[4].toFloat(),
            ),
        )
    }.getOrNull()
}

private fun parseView(name: String?): CameraView =
    runCatching { CameraView.valueOf(name.orEmpty()) }.getOrDefault(CameraView.SIDE)

private fun parseTechnique(name: String?): Technique =
    runCatching { Technique.valueOf(name.orEmpty()) }.getOrDefault(Technique.CLASSIC_DIAGONAL)

@Composable
fun SkiCoachNavHost() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val app = context.applicationContext as SkiCoachApp
    val container = app.container

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onRecord = { technique, view ->
                    container.multiViewDraft = null
                    navController.navigate("camera/${technique.name}/${view.name}")
                },
                onImported = { technique, view, path ->
                    container.multiViewDraft = null
                    navController.navigate(trimRoute(technique, view, path))
                },
                onStartMulti = { technique, views, startWithCamera ->
                    container.multiViewDraft = com.skicoach.data.MultiViewDraft(technique, views)
                    if (startWithCamera) {
                        navController.navigate("camera/${technique.name}/${views.first().name}")
                    } else {
                        navController.navigate("multiview/collect")
                    }
                },
                onSample = { path ->
                    container.multiViewDraft = null
                    navController.navigate(trimRoute(Technique.SKATE_V2, CameraView.SIDE, path))
                },
                onOpenSession = { id -> navController.navigate("result/$id") },
                onOpenHistory = { navController.navigate("history") },
                onOpenSettings = { navController.navigate("settings") },
                onOpenAthletes = { navController.navigate("athletes") },
            )
        }

        composable(
            route = "camera/{technique}/{view}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("view") { type = NavType.StringType },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            CameraScreen(
                technique = technique,
                view = view,
                onBack = { navController.popBackStack() },
                onRecorded = { path ->
                    val route = trimRoute(technique, view, path)
                    if (container.multiViewDraft != null) {
                        navController.navigate(route)
                    } else {
                        navController.navigate(route) { popUpTo("home") }
                    }
                },
            )
        }

        composable(
            route = "trim/{technique}/{view}/{path}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("view") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            TrimScreen(
                videoPath = path,
                technique = technique,
                view = view,
                onBack = { navController.popBackStack() },
                onReady = { trimmedPath ->
                    val route = selectRoute(technique, view, trimmedPath)
                    if (container.multiViewDraft != null) {
                        navController.navigate(route)
                    } else {
                        navController.navigate(route) { popUpTo("home") }
                    }
                },
            )
        }

        composable(
            route = "select/{technique}/{view}/{path}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("view") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            SelectAthleteScreen(
                videoPath = path,
                technique = technique,
                view = view,
                onBack = { navController.popBackStack() },
                onSelected = { seed ->
                    val draft = container.multiViewDraft
                    if (draft != null && view in draft.views) {
                        draft.put(MultiViewCapture(view, path, seed))
                        navController.navigate("multiview/collect") { popUpTo("home") }
                    } else {
                        navController.navigate(analysisRoute(technique, view, path, seed)) {
                            popUpTo("home")
                        }
                    }
                },
                onSkip = {
                    val draft = container.multiViewDraft
                    if (draft != null && view in draft.views) {
                        draft.put(MultiViewCapture(view, path, null))
                        navController.navigate("multiview/collect") { popUpTo("home") }
                    } else {
                        navController.navigate(analysisRoute(technique, view, path, null)) {
                            popUpTo("home")
                        }
                    }
                },
            )
        }

        composable(
            route = "analysis/{technique}/{path}?seed={seed}&view={view}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
                navArgument("seed") {
                    type = NavType.StringType
                    defaultValue = "-"
                },
                navArgument("view") {
                    type = NavType.StringType
                    defaultValue = CameraView.SIDE.name
                },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            val seed = decodeSeed(entry.arguments?.getString("seed"))
            AnalysisScreen(
                videoPath = path,
                technique = technique,
                view = view,
                seed = seed,
                onBack = { navController.popBackStack() },
                onDone = { id ->
                    navController.navigate("result/$id") {
                        popUpTo("home")
                    }
                },
            )
        }

        composable("multiview/collect") {
            val draft = container.multiViewDraft
            MultiViewCollectScreen(
                onBack = { navController.popBackStack() },
                onRecord = { view ->
                    val current = container.multiViewDraft ?: return@MultiViewCollectScreen
                    navController.navigate("camera/${current.technique.name}/${view.name}")
                },
                onImported = { view, path ->
                    val current = container.multiViewDraft ?: return@MultiViewCollectScreen
                    navController.navigate(trimRoute(current.technique, view, path))
                },
                onAnalyze = {
                    if (container.multiViewDraft != null) {
                        navController.navigate("multiview/analyze")
                    }
                },
            )
        }

        composable("multiview/analyze") {
            val draft = container.multiViewDraft
            if (draft == null) {
                navController.popBackStack()
            } else {
                MultiAnalysisScreen(
                    draft = draft,
                    onBack = { navController.popBackStack() },
                    onDone = { ids ->
                        container.lastMultiSessionIds = ids
                        navController.navigate("multiview/result") {
                            popUpTo("home")
                        }
                    },
                )
            }
        }

        composable("multiview/result") {
            val ids = container.lastMultiSessionIds
            MultiResultScreen(
                ids = ids,
                onBack = { navController.popBackStack("home", inclusive = false) },
                onOpenSession = { id -> navController.navigate("result/$id") },
                onHome = {
                    container.lastMultiSessionIds = emptyList()
                    navController.popBackStack("home", inclusive = false)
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
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenKnowledge = { navController.navigate("knowledge") },
            )
        }

        composable("athletes") {
            AthleteProfilesScreen(
                onBack = { navController.popBackStack() },
                onOpenAthlete = { id -> navController.navigate("athlete/$id") },
            )
        }

        composable(
            route = "athlete/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            AthleteDetailScreen(
                athleteId = id,
                onBack = { navController.popBackStack() },
                onOpenSession = { sessionId -> navController.navigate("result/$sessionId") },
                onOpenCompetitions = { athleteId ->
                    navController.navigate("athlete/$athleteId/competitions")
                },
            )
        }

        composable(
            route = "athlete/{id}/competitions",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            CompetitionHistoryScreen(athleteId = id, onBack = { navController.popBackStack() })
        }

        composable("knowledge") {
            KnowledgeScreen(onBack = { navController.popBackStack() })
        }
    }
}
