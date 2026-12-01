package com.optima.optimizer.data.game

import com.optima.optimizer.data.db.FavoriteGameEntity
import com.optima.optimizer.data.db.OptimaDatabase
import com.optima.optimizer.domain.repository.GameRepository
import kotlinx.coroutines.flow.Flow

class GameRepositoryImpl(private val db: OptimaDatabase) : GameRepository {
    override fun observeFavorites(): Flow<List<String>> = db.gameDao().observeFavorites()

    override suspend fun addFavorites(packages: Collection<String>) {
        val now = System.currentTimeMillis()
        db.gameDao().insertFavorites(packages.map { FavoriteGameEntity(it, now) })
    }

    override suspend fun removeFavorite(packageName: String) {
        db.gameDao().deleteFavorite(packageName)
    }
}
