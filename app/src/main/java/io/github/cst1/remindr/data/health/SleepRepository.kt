package io.github.cst1.remindr.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.cst1.remindr.data.db.SleepDao
import io.github.cst1.remindr.data.db.SleepEntity
import io.github.cst1.remindr.domain.Sleep
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class SleepRepository(private val context: Context, private val dao: SleepDao) {
    val permissions = setOf(HealthPermission.getReadPermission(SleepSessionRecord::class))

    fun available(): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    private fun client() = HealthConnectClient.getOrCreate(context)

    suspend fun granted(): Boolean = available() &&
        client().permissionController.getGrantedPermissions().containsAll(permissions)

    suspend fun importFromHealthConnect(days: Long = 14): Int {
        if (!granted()) return 0
        val now = Instant.now()
        val response = client().readRecords(
            ReadRecordsRequest(
                recordType = SleepSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(now.minus(Duration.ofDays(days)), now),
            ),
        )
        response.records.forEach {
            dao.insert(SleepEntity(start = it.startTime.toEpochMilli(), end = it.endTime.toEpochMilli(), source = "health_connect"))
        }
        return response.records.size
    }

    suspend fun logManual(start: Instant, end: Instant) {
        dao.insert(SleepEntity(start = start.toEpochMilli(), end = end.toEpochMilli(), source = "manual"))
    }

    suspend fun recent(nights: Int = 7): List<Sleep> {
        val zone = ZoneId.systemDefault()
        return dao.latest(nights).map {
            Sleep(
                Instant.ofEpochMilli(it.start).atZone(zone).toLocalDateTime(),
                Instant.ofEpochMilli(it.end).atZone(zone).toLocalDateTime(),
            )
        }
    }
}
