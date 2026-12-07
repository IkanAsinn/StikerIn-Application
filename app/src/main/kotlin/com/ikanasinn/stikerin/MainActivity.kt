package com.ikanasinn.stikerin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ikanasinn.stikerin.core.data.repository.LegacyIdMigration
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import com.ikanasinn.stikerin.navigation.StikerinNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var idMigration: LegacyIdMigration

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            StikerinTheme {
                // Packs from older versions get new ids first (StikerinApp starts it); no screen
                // may open a pack before that, or its edits would go to the old ids.
                val ready by idMigration.finished.collectAsStateWithLifecycle()
                if (ready) {
                    StikerinNavHost()
                } else {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}
