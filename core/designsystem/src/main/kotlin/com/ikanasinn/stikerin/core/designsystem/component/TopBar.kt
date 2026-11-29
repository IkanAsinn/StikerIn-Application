package com.ikanasinn.stikerin.core.designsystem.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.ikanasinn.stikerin.core.designsystem.R

enum class NavIcon { Back, Close, None }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StikerinTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navIcon: NavIcon = NavIcon.Back,
    onNavClick: () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        modifier = modifier,
        title = {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = {
            when (navIcon) {
                NavIcon.Back -> IconButton(onClick = onNavClick) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ds_back))
                }
                NavIcon.Close -> IconButton(onClick = onNavClick) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.ds_close))
                }
                NavIcon.None -> Unit
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
        ),
    )
}
