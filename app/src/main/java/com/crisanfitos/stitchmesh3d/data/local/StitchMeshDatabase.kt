package com.crisanfitos.stitchmesh3d.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.crisanfitos.stitchmesh3d.data.local.dao.PatternRoundDao
import com.crisanfitos.stitchmesh3d.data.local.dao.ProjectDao
import com.crisanfitos.stitchmesh3d.data.local.dao.ProjectPartDao
import com.crisanfitos.stitchmesh3d.data.local.dao.YarnGaugeStandardDao
import com.crisanfitos.stitchmesh3d.data.local.entity.PatternRoundEntity
import com.crisanfitos.stitchmesh3d.data.local.entity.ProjectEntity
import com.crisanfitos.stitchmesh3d.data.local.entity.ProjectPartEntity
import com.crisanfitos.stitchmesh3d.data.local.entity.YarnGaugeStandardEntity

/**
 * Base de datos principal Room para persistencia local de StitchMesh 3D.
 */
@Database(
    entities = [
        ProjectEntity::class,
        ProjectPartEntity::class,
        PatternRoundEntity::class,
        YarnGaugeStandardEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class StitchMeshDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun projectPartDao(): ProjectPartDao
    abstract fun patternRoundDao(): PatternRoundDao
    abstract fun yarnGaugeStandardDao(): YarnGaugeStandardDao

    companion object {
        const val DATABASE_NAME = "stitchmesh_local.db"

        /**
         * Migración explícita v1 -> v2 (SM-065 / SM-096):
         * Añade columnas de tipología estructural y topología por pieza sin pérdida de datos.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN structure_type TEXT NOT NULL DEFAULT 'amigurumi_3d'")
                db.execSQL("ALTER TABLE project_parts ADD COLUMN topology_type TEXT NOT NULL DEFAULT 'closed_filled'")
            }
        }
    }
}
