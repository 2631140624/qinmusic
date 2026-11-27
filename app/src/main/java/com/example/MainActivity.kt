package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.QingYinApp
import com.example.ui.theme.QingYinTheme
import com.example.viewmodel.DiscoverSearchViewModel
import com.example.viewmodel.LibraryViewModel
import com.example.viewmodel.PlayerViewModel

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { (application as QingYinApplication).container }

    private val playerViewModel: PlayerViewModel by viewModels {
        PlayerViewModel.Factory(appContainer.musicRepository, appContainer.playbackManager)
    }

    private val libraryViewModel: LibraryViewModel by viewModels {
        LibraryViewModel.Factory(appContainer.musicRepository)
    }

    private val discoverSearchViewModel: DiscoverSearchViewModel by viewModels {
        DiscoverSearchViewModel.Factory(appContainer.musicRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleWidgetLaunchIntent(intent)
        setContent {
            QingYinTheme {
                QingYinApp(
                    playerViewModel = playerViewModel,
                    libraryViewModel = libraryViewModel,
                    discoverSearchViewModel = discoverSearchViewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetLaunchIntent(intent)
    }

    private fun handleWidgetLaunchIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_NOW_PLAYING, false) == true &&
            appContainer.playbackManager.playerState.value.currentTrack != null
        ) {
            playerViewModel.expandPlayer()
        }
    }

    companion object {
        const val EXTRA_OPEN_NOW_PLAYING = "extra_open_now_playing"
    }
}
