package com.fernando.centraldomotorista.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fernando.centraldomotorista.data.local.entity.NotifiedEventEntity
import java.time.Instant

@Dao
interface NotifiedEventDao {
    @Query("SELECT event_key FROM notified_events")
    suspend fun getAllKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(events: List<NotifiedEventEntity>)

    @Query("DELETE FROM notified_events WHERE notified_at < :cutoff")
    suspend fun deleteOlderThan(cutoff: Instant)
}
