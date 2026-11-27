package com.example.data.remote

import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity

interface MusicSourceProvider {
    val sourceType: MusicSourceType
    fun getGenres(): List<String>
    suspend fun getFeatured(genre: String? = null): Result<List<TrackEntity>>
    suspend fun search(query: String): Result<List<TrackEntity>>
}
