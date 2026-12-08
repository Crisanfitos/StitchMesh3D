package com.crisanfitos.stitchmesh3d.core.geometry

import android.content.Context
import java.io.File

/**
 * Contenedor en memoria de los 3 mapas PBR fotográficos del Atlas 4x4 (2048x2048 px)
 * en formato PNG listos para incrustarse directamente en glTF 2.0 / GLB (SM-108).
 */
data class PhotoStitchTextureBundle(
    val albedoPng: ByteArray,
    val normalPng: ByteArray,
    val ormPng: ByteArray,
    val isPhotographic: Boolean
)

/**
 * Cargador y caché singleton de los assets fotográficos PBR de puntos de crochet
 * ubicados en `app/src/main/assets/stitch_textures/` (SM-108).
 */
object PhotoStitchAssetLoader {

    @Volatile
    private var cachedBundle: PhotoStitchTextureBundle? = null

    /**
     * Inicializa y cachea los PNG fotográficos desde el [Context.getAssets] de Android.
     * Seguro para llamarse en `StitchMeshApp.onCreate()` o antes del primer build GLB.
     */
    fun preloadFromContext(context: Context): PhotoStitchTextureBundle? {
        cachedBundle?.let { return it }
        return runCatching {
            val am = context.assets
            val albedo = am.open(PhotoStitchAtlas.ASSET_ALBEDO_PATH).use { it.readBytes() }
            val normal = am.open(PhotoStitchAtlas.ASSET_NORMAL_PATH).use { it.readBytes() }
            val orm = am.open(PhotoStitchAtlas.ASSET_ORM_PATH).use { it.readBytes() }
            if (isValidPng(albedo) && isValidPng(normal) && isValidPng(orm)) {
                PhotoStitchTextureBundle(
                    albedoPng = albedo,
                    normalPng = normal,
                    ormPng = orm,
                    isPhotographic = true
                ).also { cachedBundle = it }
            } else {
                null
            }
        }.getOrNull()
    }

    /**
     * Devuelve el paquete fotográfico cacheado, o intenta cargarlo desde disco en entornos JVM.
     */
    fun getOrNull(): PhotoStitchTextureBundle? {
        cachedBundle?.let { return it }
        val baseCandidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets")
        )
        for (base in baseCandidates) {
            val albedoFile = File(base, PhotoStitchAtlas.ASSET_ALBEDO_PATH)
            val normalFile = File(base, PhotoStitchAtlas.ASSET_NORMAL_PATH)
            val ormFile = File(base, PhotoStitchAtlas.ASSET_ORM_PATH)
            if (albedoFile.exists() && normalFile.exists() && ormFile.exists()) {
                val albedo = albedoFile.readBytes()
                val normal = normalFile.readBytes()
                val orm = ormFile.readBytes()
                if (isValidPng(albedo) && isValidPng(normal) && isValidPng(orm)) {
                    return PhotoStitchTextureBundle(
                        albedoPng = albedo,
                        normalPng = normal,
                        ormPng = orm,
                        isPhotographic = true
                    ).also { cachedBundle = it }
                }
            }
        }
        return null
    }

    /**
     * Verifica la firma mágica de 8 bytes del estándar PNG.
     */
    fun isValidPng(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return false
        return bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
    }

    /**
     * Lee el ancho y alto de la cabecera IHDR de un PNG sin depender de BitmapFactory Android.
     */
    fun readPngDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (!isValidPng(bytes)) return null
        val width = ((bytes[16].toInt() and 0xFF) shl 24) or
            ((bytes[17].toInt() and 0xFF) shl 16) or
            ((bytes[18].toInt() and 0xFF) shl 8) or
            (bytes[19].toInt() and 0xFF)
        val height = ((bytes[20].toInt() and 0xFF) shl 24) or
            ((bytes[21].toInt() and 0xFF) shl 16) or
            ((bytes[22].toInt() and 0xFF) shl 8) or
            (bytes[23].toInt() and 0xFF)
        return width to height
    }
}
