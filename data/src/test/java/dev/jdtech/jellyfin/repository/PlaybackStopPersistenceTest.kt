package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import java.lang.reflect.Proxy
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStopPersistenceTest {
    private val user = UUID(0, 1)
    private val item = UUID(0, 2)

    @Test
    fun `unknown completion leaves existing played and resume data untouched`() = runTest {
        val writes = mutableListOf<String>()
        database(writes).persistPlaybackStop(user, item, 500L, null)
        database(writes).persistPlaybackStop(user, item, null, null)
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun `known duration preserves existing thresholds and captured user ownership`() = runTest {
        val writes = mutableListOf<String>()
        val database = database(writes)
        database.persistPlaybackStop(user, item, 500L, 5)
        database.persistPlaybackStop(user, item, 500L, 50)
        database.persistPlaybackStop(user, item, 500L, 95)
        assertEquals(
            listOf(
                "position:$user:0",
                "played:$user:false",
                "position:$user:500",
                "played:$user:false",
                "position:$user:0",
                "played:$user:true",
            ),
            writes,
        )
    }

    private fun database(writes: MutableList<String>): ServerDatabaseDao =
        Proxy.newProxyInstance(
            ServerDatabaseDao::class.java.classLoader,
            arrayOf(ServerDatabaseDao::class.java),
        ) { _, method, args ->
            when (method.name) {
                "setPlaybackPositionTicks" -> {
                    assertEquals(item, args!![0])
                    writes += "position:${args[1]}:${args[2]}"
                }
                "setPlayed" -> {
                    assertEquals(item, args!![1])
                    writes += "played:${args[0]}:${args[2]}"
                }
                else -> error("Unexpected database operation ${method.name}")
            }
            Unit
        } as ServerDatabaseDao
}
