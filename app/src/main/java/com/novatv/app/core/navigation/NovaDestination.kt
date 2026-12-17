package com.novatv.app.core.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.novatv.app.data.model.MediaType

enum class NovaDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME(
        route = "home",
        label = "الرئيسية",
        icon = Icons.Rounded.Home
    ),
    SEARCH(
        route = "search",
        label = "بحث",
        icon = Icons.Rounded.Search
    ),
    LIVE_TV(
        route = "live_tv",
        label = "البث المباشر",
        icon = Icons.Rounded.LiveTv
    ),
    MOVIES(
        route = "movies",
        label = "الأفلام",
        icon = Icons.Rounded.Movie
    ),
    MY_LIST(
        route = "my_list",
        label = "قائمتي",
        icon = Icons.Rounded.BookmarkBorder
    ),
    SETTINGS(
        route = "settings",
        label = "الإعدادات",
        icon = Icons.Rounded.Settings
    );

    companion object {
        fun fromRoute(route: String?): NovaDestination {
            return entries.firstOrNull { route?.startsWith(it.route) == true } ?: HOME
        }
    }
}

object NovaRoutes {
    const val MEDIA_DETAIL_PATTERN = "detail/{mediaType}/{mediaId}"
    const val PLAYER = "player"

    fun mediaDetail(mediaType: MediaType, mediaId: Int): String =
        "detail/${mediaType.routeValue}/$mediaId"
}
