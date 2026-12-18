package com.focusclass.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.data.local.SessionLocalStore
import com.focusclass.app.data.model.UserRole
import com.focusclass.app.data.repository.AuthRepository
import com.focusclass.app.ui.auth.LoginScreen
import com.focusclass.app.ui.auth.OnboardingCheckScreen
import com.focusclass.app.ui.student.QrScanScreen
import com.focusclass.app.ui.student.StudentHomeScreen
import com.focusclass.app.ui.student.StudyModeScreen
import com.focusclass.app.ui.teacher.CardSetupScreen
import com.focusclass.app.ui.teacher.SessionAttendanceScreen
import com.focusclass.app.ui.teacher.StudentsRosterScreen
import com.focusclass.app.ui.teacher.TeacherHomeScreen
import com.focusclass.app.ui.teacher.TeacherSessionScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

object Routes {
    const val SPLASH = "splash"
    const val LOGIN = "login"
    const val ONBOARDING = "onboarding"
    const val TEACHER_HOME = "teacher_home"
    const val CARD_SETUP = "card_setup"
    const val STUDENTS_ROSTER = "students_roster"
    const val TEACHER_SESSION = "teacher_session"
    const val SESSION_ATTENDANCE = "session_attendance/{sessionId}"
    const val STUDENT_HOME = "student_home"
    const val QR_SCAN_JOIN = "qr_scan_join"
    const val STUDY_MODE = "study_mode"

    fun sessionAttendance(sessionId: String): String = "session_attendance/$sessionId"
}

@HiltViewModel
class AppBootstrapViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val sessionLocalStore: SessionLocalStore
) : ViewModel() {

    private val _startRoute = MutableStateFlow<String?>(null)
    val startRoute: StateFlow<String?> = _startRoute.asStateFlow()

    init {
        resolveInitialDestination()
    }

    private fun resolveInitialDestination() {
        viewModelScope.launch {
            val activeLocal = sessionLocalStore.getActiveSession()
            if (activeLocal != null) {
                _startRoute.value = Routes.STUDY_MODE
                return@launch
            }

            val sessionStatus = withTimeoutOrNull(5_000L) {
                authRepository.sessionStatus.first { it !is SessionStatus.Initializing }
            }

            if (sessionStatus !is SessionStatus.Authenticated && !authRepository.isLoggedIn()) {
                _startRoute.value = Routes.LOGIN
                return@launch
            }

            val profile = authRepository.getCurrentProfile().getOrNull()
            if (profile == null) {
                _startRoute.value = Routes.LOGIN
                return@launch
            }

            _startRoute.value = when (profile.userRole) {
                UserRole.TEACHER -> Routes.TEACHER_HOME
                UserRole.STUDENT -> {
                    val onboarded = sessionLocalStore.onboardingCompletedFlow.first()
                    if (onboarded) Routes.STUDENT_HOME else Routes.ONBOARDING
                }
            }
        }
    }

    suspend fun resolvePostLoginRoute(role: UserRole): String {
        return when (role) {
            UserRole.TEACHER -> Routes.TEACHER_HOME
            UserRole.STUDENT -> {
                val active = sessionLocalStore.getActiveSession()
                if (active != null) return Routes.STUDY_MODE
                val onboarded = sessionLocalStore.onboardingCompletedFlow.first()
                if (onboarded) Routes.STUDENT_HOME else Routes.ONBOARDING
            }
        }
    }
}

@Composable
fun AppNavGraph(
    incomingNfcPayload: FocusPayload?,
    onConsumeIncomingNfc: () -> Unit,
    bootstrapViewModel: AppBootstrapViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val resolvedStart by bootstrapViewModel.startRoute.collectAsStateWithLifecycle()

    var pendingStudentJoinPayload by remember { mutableStateOf<FocusPayload?>(null) }

    LaunchedEffect(incomingNfcPayload) {
        if (incomingNfcPayload != null) {
            pendingStudentJoinPayload = incomingNfcPayload
            onConsumeIncomingNfc()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.SPLASH
    ) {
        composable(Routes.SPLASH) {
            LaunchedEffect(resolvedStart) {
                val target = resolvedStart ?: return@LaunchedEffect
                navController.navigate(target) {
                    popUpTo(Routes.SPLASH) { inclusive = true }
                }
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        composable(Routes.LOGIN) {
            var pendingRoleNavigation by remember { mutableStateOf<UserRole?>(null) }

            LaunchedEffect(pendingRoleNavigation) {
                val role = pendingRoleNavigation ?: return@LaunchedEffect
                val target = bootstrapViewModel.resolvePostLoginRoute(role)
                navController.navigate(target) {
                    popUpTo(Routes.LOGIN) { inclusive = true }
                }
            }

            LoginScreen(
                onAuthenticated = { profile ->
                    pendingRoleNavigation = profile.userRole
                }
            )
        }

        composable(Routes.ONBOARDING) {
            OnboardingCheckScreen(
                onFinished = {
                    navController.navigate(Routes.STUDENT_HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.TEACHER_HOME) {
            TeacherHomeScreen(
                onOpenCardSetup = { navController.navigate(Routes.CARD_SETUP) },
                onOpenStudentsRoster = { navController.navigate(Routes.STUDENTS_ROSTER) },
                onOpenActiveSession = { navController.navigate(Routes.TEACHER_SESSION) },
                onSignedOut = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.CARD_SETUP) {
            CardSetupScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.STUDENTS_ROSTER) {
            StudentsRosterScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.TEACHER_SESSION) {
            TeacherSessionScreen(
                onOpenAttendance = { sessionId ->
                    navController.navigate(Routes.sessionAttendance(sessionId))
                },
                onSessionEnded = {
                    navController.navigate(Routes.TEACHER_HOME) {
                        popUpTo(Routes.TEACHER_HOME) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = Routes.SESSION_ATTENDANCE,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
        ) {
            SessionAttendanceScreen(
                onOpenStudentsRoster = { navController.navigate(Routes.STUDENTS_ROSTER) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.STUDENT_HOME) {
            StudentHomeScreen(
                pendingExternalPayload = pendingStudentJoinPayload,
                onConsumeExternalPayload = { pendingStudentJoinPayload = null },
                onOpenQrScanner = { navController.navigate(Routes.QR_SCAN_JOIN) },
                onOpenPermissionsCheck = { navController.navigate(Routes.ONBOARDING) },
                onSessionJoined = {
                    navController.navigate(Routes.STUDY_MODE) {
                        popUpTo(Routes.STUDENT_HOME) { inclusive = true }
                    }
                },
                onSignedOut = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.QR_SCAN_JOIN) {
            QrScanScreen(
                title = "مسح كود دخول الحصة",
                hintText = "وجّه الكاميرا نحو كود الـ QR المعروض لدى المدرس",
                onPayloadScanned = { payload ->
                    pendingStudentJoinPayload = payload
                    navController.popBackStack()
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.STUDY_MODE) {
            StudyModeScreen(
                onUnlockedAndExit = {
                    navController.navigate(Routes.STUDENT_HOME) {
                        popUpTo(Routes.STUDY_MODE) { inclusive = true }
                    }
                }
            )
        }
    }
}