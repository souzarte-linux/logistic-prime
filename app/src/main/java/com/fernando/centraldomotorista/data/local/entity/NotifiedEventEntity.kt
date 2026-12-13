package com.fernando.centraldomotorista.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(tableName = "notified_events")
data class NotifiedEventEntity(
    @PrimaryKey
    @ColumnInfo(name = "event_key")
    val eventKey: String,

    @ColumnInfo(name = "notified_at")
    val notifiedAt: Instant
)
