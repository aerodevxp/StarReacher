package com.starreacher.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * Star-themed card: a navy gradient panel with a thin starlight-to-star-blue rim and a faint glow
 * in the corner. Replaces the flat Material card so panels sit on the starfield instead of
 * looking like grey slabs.
 */
@Composable
fun StarCard(
    modifier: Modifier = Modifier,
    accent: Color = Starlight,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF1A2A4D), Color(0xFF0D1629)),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.6f),
                        StarBlue.copy(alpha = 0.28f),
                        StarBlue.copy(alpha = 0.06f),
                    ),
                ),
                shape = shape,
            )
            .then(modifier),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.12f), Color.Transparent),
                        radius = 620f,
                    ),
                ),
        )
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * Star-themed top bar: same layout as Material's [TopAppBar] but fully transparent so the
 * starfield shows through, with starlight titles and star-blue action icons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarTopBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = title,
        navigationIcon = navigationIcon,
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.primary,
            navigationIconContentColor = MaterialTheme.colorScheme.primary,
            actionIconContentColor = MaterialTheme.colorScheme.secondary,
        ),
    )
}

/**
 * Shared bottom navigation: Workouts, Cardio, Nutrition and Profile, so the nutrition tracker is
 * its own pane reachable in one tap from every root screen.
 */
@Composable
fun StarBottomBar(vm: StarReacherViewModel, current: Screen) {
    NavigationBar(
        containerColor = Color(0xFF0A1122),
        tonalElevation = 0.dp,
        modifier = Modifier.border(
            width = 0.5.dp,
            brush = Brush.verticalGradient(
                listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), Color.Transparent),
            ),
            shape = RoundedCornerShape(0.dp),
        ),
    ) {
        StarNavItem("Workouts", Icons.Default.Home, current == Screen.Programs) {
            vm.navigate(Screen.Programs)
        }
        StarNavItem("Cardio", Icons.Default.Favorite, current == Screen.Cardio) {
            vm.openCardio()
        }
        StarNavItem("Nutrition", Icons.Default.List, current == Screen.Diet) {
            vm.openDiet()
        }
        StarNavItem("Profile", Icons.Default.Person, current == Screen.Profile) {
            vm.openProfile()
        }
    }
}

@Composable
private fun RowScope.StarNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label, maxLines = 1) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = scheme.primary,
            selectedTextColor = scheme.primary,
            indicatorColor = scheme.primary.copy(alpha = 0.18f),
            unselectedIconColor = scheme.secondary.copy(alpha = 0.85f),
            unselectedTextColor = scheme.secondary.copy(alpha = 0.85f),
        ),
    )
}
