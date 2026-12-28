package com.pdfreader.app.navigation

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pdfreader.feature.annotations.AllAnnotationsRoute
import com.pdfreader.feature.bookmarks.BookmarksRoute
import com.pdfreader.feature.library.FolderRoute
import com.pdfreader.feature.library.LibraryRoute
import com.pdfreader.feature.library.StorageBrowserRoute
import com.pdfreader.feature.search.SearchRoute
import com.pdfreader.feature.settings.SettingsRoute
import com.pdfreader.feature.spatial.SpatialRoute
import com.pdfreader.feature.tts.ui.AudioRoute
import com.pdfreader.feature.tts.ui.PlayerRoute
import com.pdfreader.feature.viewer.ViewerRoute
import com.pdfreader.core.common.model.ReadingMode

object Routes {
    const val LIBRARY = "library"
    const val AUDIO = "audio"
    const val BOOKMARKS = "bookmarks"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val PLAYER = "player"
    const val ANNOTATIONS = "annotations"
    const val STORAGE = "storage"

    fun folder(folderId: Long, path: String): String = "folder/$folderId?folderPath=${Uri.encode(path)}"
    fun storage(path: String = ""): String =
        if (path.isBlank()) STORAGE else "storage?storagePath=${Uri.encode(path)}"
    fun viewer(documentId: String, page: Int = 0, query: String = ""): String {
        val base = "viewer/$documentId?page=$page"
        return if (query.isBlank()) base else "$base&query=${Uri.encode(query)}"
    }
    fun spatial(documentId: String, page: Int = 0, mode: ReadingMode): String {
        val modeArg = if (mode == ReadingMode.AR) "ar" else "virtual"
        return "spatial/$documentId?page=$page&mode=$modeArg"
    }
}

private data class TopDestination(val route: String, val label: String, val icon: ImageVector)

private val topDestinations = listOf(
    TopDestination(Routes.LIBRARY, "Library", Icons.Filled.LibraryBooks),
    TopDestination(Routes.AUDIO, "Audio", Icons.Filled.VolumeUp),
    TopDestination(Routes.BOOKMARKS, "Bookmarks", Icons.Filled.Bookmarks),
    TopDestination(Routes.SETTINGS, "Settings", Icons.Filled.Settings),
)

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = topDestinations.any { it.route == currentRoute }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    for (dest in topDestinations) {
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = {
                                if (currentRoute != dest.route) {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.LIBRARY,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            composable(Routes.LIBRARY) {
                LibraryRoute(
                    onOpenDocument = { documentId -> navController.navigate(Routes.viewer(documentId)) },
                    onOpenFolder = { folderId, path -> navController.navigate(Routes.folder(folderId, path)) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onBrowseStorage = { navController.navigate(Routes.storage()) },
                )
            }
            composable(
                route = "storage?storagePath={storagePath}",
                arguments = listOf(
                    navArgument("storagePath") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val storagePath = entry.arguments?.getString("storagePath").orEmpty()
                StorageBrowserRoute(
                    path = storagePath,
                    onBack = { navController.popBackStack() },
                    onOpenPath = { path -> navController.navigate(Routes.storage(path)) },
                    onOpenDocument = { documentId -> navController.navigate(Routes.viewer(documentId)) },
                )
            }
            composable(
                route = "folder/{folderId}?folderPath={folderPath}",
                arguments = listOf(
                    navArgument("folderId") { type = NavType.LongType },
                    navArgument("folderPath") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val folderId = entry.arguments?.getLong("folderId") ?: -1L
                FolderRoute(
                    folderId = folderId,
                    onBack = { navController.popBackStack() },
                    onOpenDocument = { documentId -> navController.navigate(Routes.viewer(documentId)) },
                    onOpenFolder = { id, path -> navController.navigate(Routes.folder(id, path)) },
                )
            }
            composable(
                route = "viewer/{documentId}?page={page}&query={query}",
                arguments = listOf(
                    navArgument("documentId") { type = NavType.StringType },
                    navArgument("page") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("query") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                ViewerRoute(
                    onBack = { navController.popBackStack() },
                    onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                    onOpenSpatial = { docId, page, mode -> navController.navigate(Routes.spatial(docId, page, mode)) },
                )
            }
            composable(
                route = "spatial/{documentId}?page={page}&mode={mode}",
                arguments = listOf(
                    navArgument("documentId") { type = NavType.StringType },
                    navArgument("page") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("mode") { type = NavType.StringType; defaultValue = "virtual" },
                ),
            ) {
                SpatialRoute(
                    onBack = { navController.popBackStack() },
                    onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.SEARCH) {
                SearchRoute(
                    onBack = { navController.popBackStack() },
                    onOpenDocument = { documentId, page, query -> navController.navigate(Routes.viewer(documentId, page, query)) },
                )
            }
            composable(Routes.AUDIO) {
                AudioRoute(
                    onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                    onOpenDocument = { documentId -> navController.navigate(Routes.viewer(documentId)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.PLAYER) {
                PlayerRoute(
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.BOOKMARKS) {
                BookmarksRoute(
                    onOpenDocument = { documentId, page -> navController.navigate(Routes.viewer(documentId, page)) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsRoute(
                    onOpenAllAnnotations = { navController.navigate(Routes.ANNOTATIONS) },
                )
            }
            composable(Routes.ANNOTATIONS) {
                AllAnnotationsRoute(
                    onBack = { navController.popBackStack() },
                    onOpenDocument = { documentId, page -> navController.navigate(Routes.viewer(documentId, page)) },
                )
            }
        }
    }
}
