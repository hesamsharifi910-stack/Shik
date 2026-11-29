package com.shik.app.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.profile.ProfileSetupScreen
import com.shik.app.ui.locale.ShikAppRoot
import com.shik.app.ui.locale.ShikLanguage
import com.shik.app.ui.theme.shikPageTransition
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private enum class OnboardingRoute {
    PERMISSIONS,
    PROFILE,
    TUTORIAL
}

@Composable
fun OnboardingNavGraph(
    repository: UserPreferencesRepository,
    homeContent: @Composable (ShikUserProfile) -> Unit
) {
    val profileState = produceState<ShikUserProfile?>(initialValue = null, key1 = repository) {
        repository.profile.collect { value = it }
    }
    val profile = profileState.value
    val scope = rememberCoroutineScope()
    var currentRoute by rememberSaveable { mutableStateOf(OnboardingRoute.PERMISSIONS) }

    if (profile == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        ShikAppRoot(language = ShikLanguage.fromTag(profile.language)) {
            if (profile.isOnboardingCompleted) {
                homeContent(profile)
            } else {
                val layoutDirection = LocalLayoutDirection.current
                AnimatedContent(
                    targetState = currentRoute,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        shikPageTransition(
                            isForward = targetState.ordinal >= initialState.ordinal,
                            layoutDirection = layoutDirection,
                            reducedMotion = profile.batterySaverEnabled
                        )
                    },
                    contentKey = { it },
                    label = "shik_onboarding_transition"
                ) { route ->
                    when (route) {
                        OnboardingRoute.PERMISSIONS -> PermissionsScreen(
                            onContinue = { currentRoute = OnboardingRoute.PROFILE }
                        )
                        OnboardingRoute.PROFILE -> ProfileSetupScreen(
                            initialProfile = profile,
                            repository = repository,
                            onContinue = { currentRoute = OnboardingRoute.TUTORIAL }
                        )
                        OnboardingRoute.TUTORIAL -> TutorialScreen(
                            onFinish = {
                                scope.launch { repository.markOnboardingCompleted() }
                            }
                        )
                    }
                }
            }
        }
    }
}
