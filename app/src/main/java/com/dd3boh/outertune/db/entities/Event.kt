package com.dd3boh.outertune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDateTime

@Immutable
@Entity(
    tableName = "event",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["endedAtEpochMs"]),
        Index(value = ["sourceKey"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(index = true) val songId: String,
    val timestamp: LocalDateTime,
    val playTime: Long,
    /** Real epoch for new local events. Legacy wall-clock timestamps keep their old semantics. */
    val endedAtEpochMs: Long? = null,
    /** Reserved for locally imported, proven foreign event identities. Never logged or transmitted. */
    val sourceKey: String? = null,
    @ColumnInfo(defaultValue = "0") val isSkip: Boolean = false,
    @ColumnInfo(defaultValue = "1") val isDurationKnown: Boolean = true,
    /** Keep the existing minimum-play threshold for History, even when statistics record a short listen. */
    @ColumnInfo(defaultValue = "1") val countsAsHistory: Boolean = true,
)
