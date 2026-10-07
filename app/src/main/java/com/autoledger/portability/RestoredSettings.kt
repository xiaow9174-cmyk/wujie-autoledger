package com.autoledger.portability

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/** After a restore this row is the authoritative settings snapshot, in the same transaction as bills. */
@Entity(tableName = "restored_settings")
data class RestoredSettings(@PrimaryKey val id: Int = 1, val json: String)
@Dao
interface RestoredSettingsDao {
    @Query("SELECT * FROM restored_settings WHERE id = 1") fun observe(): Flow<RestoredSettings?>
    @Query("SELECT * FROM restored_settings WHERE id = 1") suspend fun get(): RestoredSettings?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: RestoredSettings)
    @Query("DELETE FROM restored_settings") suspend fun reset()
}
