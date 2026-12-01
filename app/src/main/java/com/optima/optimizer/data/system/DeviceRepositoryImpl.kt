package com.optima.optimizer.data.system

import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.repository.DeviceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DeviceRepositoryImpl(
    private val battery: BatteryReader,
    private val memory: MemoryReader,
    private val cpu: CpuReader,
    private val thermal: ThermalReader,
    val storage: StorageReader,
) : DeviceRepository {

    // CpuReader keeps small caches that are not thread-safe.
    private val mutex = Mutex()

    override suspend fun snapshot(): DeviceSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val b = battery.read()
            DeviceSnapshot(
                battery = b,
                memory = memory.read(),
                cpu = cpu.read(),
                thermal = thermal.read(b.temperatureC),
                storage = storage.read(),
                timestamp = System.currentTimeMillis(),
            )
        }
    }

    override fun observe(intervalMs: Long): Flow<DeviceSnapshot> = flow {
        while (currentCoroutineContext().isActive) {
            emit(snapshot())
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)
}
