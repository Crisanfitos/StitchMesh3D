package com.crisanfitos.stitchmesh3d.ui.navigation

/**
 * Destinos y rutas del grafo de navegación de StitchMesh 3D.
 * Conforme a Documentación/app_flow_navigation.md (§1) y SM-025.
 */
sealed class StitchMeshDestination(val route: String) {

    /**
     * Pantalla de comprobación de sesión y Splash animado.
     */
    data object Splash : StitchMeshDestination("splash")

    /**
     * Biblioteca y explorador de proyectos.
     */
    data object Dashboard : StitchMeshDestination("dashboard")

    /**
     * Entorno CAD paramétrico y editor reactivo de vueltas.
     */
    data object Workspace : StitchMeshDestination("workspace/{projectId}") {
        const val ARG_PROJECT_ID = "projectId"

        fun createRoute(projectId: String): String = "workspace/$projectId"
    }

    /**
     * Calibrador dimensional de tensión y muestra 10x10 (CYC).
     */
    data object TensionCalibration : StitchMeshDestination("tension_calibration?projectId={projectId}") {
        const val ARG_PROJECT_ID = "projectId"

        fun createRoute(projectId: String? = null): String {
            return if (!projectId.isNullOrBlank()) {
                "tension_calibration?projectId=$projectId"
            } else {
                "tension_calibration"
            }
        }
    }

    /**
     * Entorno CAD de ensamblado multipieza 3D con Scene Graph e Inspector (SM-055).
     */
    data object Assembly : StitchMeshDestination("assembly/{projectId}") {
        const val ARG_PROJECT_ID = "projectId"

        fun createRoute(projectId: String): String = "assembly/$projectId"
    }
}

