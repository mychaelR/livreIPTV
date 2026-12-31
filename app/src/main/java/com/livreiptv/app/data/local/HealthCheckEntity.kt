package com.livreiptv.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Ultima verificacao de cada canal em tabela separada.
 * Assim o scan em background pode atualizar o horario de checagem sem
 * invalidar as consultas pesadas da tela (canais/grupos/contadores do Room).
 */
@Entity(tableName = "health_checks")
data class HealthCheckEntity(
    @PrimaryKey val channelId: Long,
    val lastCheckedAt: Long = 0L
)
