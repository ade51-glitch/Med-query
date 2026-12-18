package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TokenDao {
    @Query("SELECT * FROM tokens ORDER BY tokenNumber ASC, id ASC")
    fun observeAllTokens(): Flow<List<TokenEntity>>

    @Query("SELECT COUNT(*) FROM tokens")
    suspend fun getTokenCount(): Int

    @Query("SELECT * FROM tokens WHERE status = 'SERVING' LIMIT 1")
    suspend fun getCurrentServing(): TokenEntity?

    @Query("SELECT * FROM tokens WHERE status = 'WAITING' ORDER BY tokenNumber ASC, id ASC LIMIT 1")
    suspend fun getNextWaiting(): TokenEntity?

    @Query("SELECT * FROM tokens WHERE tokenNumber = :tokenNumber ORDER BY id DESC LIMIT 1")
    suspend fun findByTokenNumber(tokenNumber: Int): TokenEntity?

    @Query("SELECT * FROM tokens WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): TokenEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertToken(token: TokenEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTokens(tokens: List<TokenEntity>)

    @Update
    suspend fun updateToken(token: TokenEntity)

    @Query("DELETE FROM tokens")
    suspend fun clearAllTokens()
}

@Dao
interface DeskDao {
    @Query("SELECT * FROM desks ORDER BY id ASC")
    fun observeAllDesks(): Flow<List<DeskEntity>>

    @Query("SELECT COUNT(*) FROM desks")
    suspend fun getDeskCount(): Int

    @Query("SELECT * FROM desks WHERE id = :id LIMIT 1")
    suspend fun getDeskById(id: Long): DeskEntity?

    @Query("SELECT * FROM desks ORDER BY id ASC LIMIT 1")
    suspend fun getFirstDesk(): DeskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDesk(desk: DeskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDesks(desks: List<DeskEntity>)

    @Update
    suspend fun updateDesk(desk: DeskEntity)

    @Query("DELETE FROM desks WHERE id = :id")
    suspend fun deleteDeskById(id: Long)
}

@Dao
interface ClinicConfigDao {
    @Query("SELECT * FROM clinic_config WHERE id = 1")
    fun observeConfig(): Flow<ClinicConfigEntity?>

    @Query("SELECT * FROM clinic_config WHERE id = 1")
    suspend fun getConfig(): ClinicConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveConfig(config: ClinicConfigEntity)
}
