package com.dailyrecord.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CountdownDao {
    // 置顶功能已移除：按 sortOrder 单一序列排序（v10 起 isPinned 列已从表结构精简）
    @Query("SELECT * FROM countdowns ORDER BY sortOrder ASC, targetDate ASC")
    fun all(): Flow<List<CountdownEntity>>

    @Query("SELECT * FROM countdowns WHERE id = :id")
    suspend fun byId(id: String): CountdownEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: CountdownEntity)

    @Update
    suspend fun update(item: CountdownEntity)

    @Delete
    suspend fun delete(item: CountdownEntity)

    @Query("UPDATE countdowns SET sortOrder = :order WHERE id = :id")
    suspend fun updateSortOrder(id: String, order: Int)

    @Query("DELETE FROM countdowns")
    suspend fun clear()
}

@Dao
interface RecordDao {
    @Query("SELECT * FROM records ORDER BY date DESC, createdAt DESC")
    fun all(): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun byId(id: String): RecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: RecordEntity)

    @Update
    suspend fun update(item: RecordEntity)

    @Delete
    suspend fun delete(item: RecordEntity)

    @Query("DELETE FROM records")
    suspend fun clear()
}

@Dao
interface PeriodDao {
    @Query("SELECT * FROM periods ORDER BY startDate DESC, createdAt DESC")
    fun all(): Flow<List<PeriodEntity>>

    @Query("SELECT * FROM periods WHERE id = :id")
    suspend fun byId(id: String): PeriodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PeriodEntity)

    @Update
    suspend fun update(item: PeriodEntity)

    @Delete
    suspend fun delete(item: PeriodEntity)

    @Query("DELETE FROM periods")
    suspend fun clear()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY createdAt ASC")
    fun all(): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CategoryEntity>)

    @Update
    suspend fun update(item: CategoryEntity)

    @Delete
    suspend fun delete(item: CategoryEntity)

    @Query("DELETE FROM categories")
    suspend fun clear()
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY createdAt ASC")
    fun all(): Flow<List<TagEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: TagEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<TagEntity>)

    @Update
    suspend fun update(item: TagEntity)

    @Delete
    suspend fun delete(item: TagEntity)

    @Query("DELETE FROM tags")
    suspend fun clear()
}
