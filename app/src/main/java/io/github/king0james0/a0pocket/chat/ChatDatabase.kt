package io.github.king0james0.a0pocket.chat

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import io.github.king0james0.a0pocket.ssh.KnownHostDao
import io.github.king0james0.a0pocket.ssh.KnownHostEntity

@Database(
    entities = [ChatMessageEntity::class, KnownHostEntity::class],
    version = 3,
    exportSchema = false
)
abstract class ChatDatabase : RoomDatabase() {

    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun knownHostDao(): KnownHostDao

    companion object {
        private const val NAME = "chat.db"

        @Volatile
        private var INSTANCE: ChatDatabase? = null

        fun get(context: Context): ChatDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChatDatabase::class.java,
                    NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
