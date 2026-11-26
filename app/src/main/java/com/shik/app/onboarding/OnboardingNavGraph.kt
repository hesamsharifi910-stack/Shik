package com.shik.app.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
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
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.profile.ProfileSetupScreen
import com.shik.app.ui.locale.ShikAppRoot
import com.shik.app.ui.locale.ShikLanguage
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
                AnimatedContent(
                    targetState = currentRoute,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        (slideInHorizontally(
                            initialOffsetX = { fullWidth -> fullWidth },
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                        ) + fadeIn()).togetherWith(
                            slideOutHorizontally(
                                targetOffsetX = { fullWidth -> -fullWidth / 4 },
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                            ) + fadeOut()
                        )
                    },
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
