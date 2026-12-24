package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.model.ResearchStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResearchHubPersistenceTest {

    private lateinit var db: ResearchDatabase
    private lateinit var repository: ResearchRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ResearchRepository(db.researchDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `room saves reloads updates and deletes research with sources`() = runTest {
        val created = repository.createInitialRecord(
            queryDescription = "Persistencia local con Room",
            expectedResults = "Sobrevivir al reinicio",
            url = "https://example.org/room"
        )

        val fetched = repository.getById(created.id)
        assertNotNull(fetched)
        assertEquals(ResearchStatus.PENDING, fetched!!.status)
        assertEquals(1, fetched.sources.size)
        assertEquals("https://example.org/room", fetched.sources.first().originalUrl)

        repository.updateMetadata(
            id = created.id,
            title = "Título editado",
            queryDescription = fetched.queryDescription,
            expectedResults = fetched.expectedResults,
            summary = "Resumen editado",
            development = "Desarrollo editado",
            supplementaryMaterial = "Extra",
            provisionalSynthesis = "Síntesis provisional editada"
        )
        repository.updateTaskState(created.id, ResearchStatus.COMPLETED, 100, null)

        val all = repository.observeAll().first()
        assertEquals(1, all.size)
        assertEquals("Título editado", all.first().title)
        assertEquals(ResearchStatus.COMPLETED, all.first().status)

        repository.deleteById(created.id)
        assertNull(repository.getById(created.id))
        assertTrue(repository.observeAll().first().isEmpty())
    }
}
