package com.royalyt.music.data

import android.content.Context
import com.royalyt.music.data.local.MusicDao
import com.royalyt.music.data.local.RoyalMusicDatabase

/**
 * Modular entry point for Room database access.
 * Wraps the existing [RoyalMusicDatabase] singleton so schema version and migrations stay intact.
 */
object AppDatabase {
    fun getInstance(context: Context): RoyalMusicDatabase =
        RoyalMusicDatabase.getInstance(context.applicationContext)

    fun musicDao(context: Context): MusicDao =
        getInstance(context).musicDao()
}
