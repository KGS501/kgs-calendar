package com.kgs.calendar.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Migrations of the schema versions iOS and desktop installs can be on; Android runs them after its older ones. */
object KgsSharedMigrations {
    val ALL: Array<Migration> get() = arrayOf(MIGRATION_22_23, MIGRATION_23_24)

    private val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(connection: SQLiteConnection) {
            // A calendar move deletes its source only after the destination was acknowledged.
            connection.execSQL("ALTER TABLE pending_mutations ADD COLUMN dependsOnMutationId INTEGER")
            // The server's version of a resource this app could not import, kept for a later retry.
            connection.execSQL("ALTER TABLE calendar_resources ADD COLUMN quarantinedEtag TEXT")
            connection.execSQL("ALTER TABLE calendar_resources ADD COLUMN quarantinedRawIcs TEXT")
        }
    }

    private val MIGRATION_23_24 = object : Migration(23, 24) {
        override fun migrate(connection: SQLiteConnection) {
            // Single dates and the rest of a series in "Recently deleted"; older items are whole.
            connection.execSQL("ALTER TABLE trashed_items ADD COLUMN scope TEXT NOT NULL DEFAULT 'all'")
            connection.execSQL("ALTER TABLE trashed_items ADD COLUMN occurrenceMillis INTEGER")
            connection.execSQL("ALTER TABLE trashed_items ADD COLUMN seriesJson TEXT")
        }
    }
}
