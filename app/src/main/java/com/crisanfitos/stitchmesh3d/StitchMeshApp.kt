package com.crisanfitos.stitchmesh3d

import android.app.Application
import com.crisanfitos.stitchmesh3d.data.sync.SupabaseSyncCoroutineWorker
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.utils.Utils
import dagger.hilt.android.HiltAndroidApp

/**
 * Clase principal de aplicación de StitchMesh 3D.
 * Inicializa el grafo de dependencias de Hilt para toda la aplicación, el motor nativo de Google Filament
 * y la planificación periódica de sincronización offline-first con WorkManager (SM-100).
 */
@HiltAndroidApp
class StitchMeshApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            Filament.init()
            Gltfio.init()
            Utils.init()
        } catch (_: Throwable) {
            // En entornos JVM unit tests las librerías JNI de Filament no están presentes en host
        }
        runCatching {
            com.crisanfitos.stitchmesh3d.core.geometry.PhotoStitchAssetLoader.preloadFromContext(this)
        }
        runCatching {
            SupabaseSyncCoroutineWorker.enqueuePeriodicSync(this)
        }
    }
}
