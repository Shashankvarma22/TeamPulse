package com.cutm.TeamPulse.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cutm.TeamPulse.data.local.entity.TeacherRecognitionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TeacherRecognitionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(recognition: TeacherRecognitionEntity)

    /** Live list of recognitions received by a student, newest first. */
    @Query("SELECT * FROM teacher_recognitions WHERE studentEmail = :email ORDER BY issuedAt DESC")
    fun observeByStudent(email: String): Flow<List<TeacherRecognitionEntity>>

    /** All recognitions within a project, newest first (teacher analytics). */
    @Query("SELECT * FROM teacher_recognitions WHERE projectId = :projectId ORDER BY issuedAt DESC")
    fun observeByProject(projectId: String): Flow<List<TeacherRecognitionEntity>>

    @Query("DELETE FROM teacher_recognitions WHERE recognitionId = :id")
    suspend fun deleteById(id: String)
}
