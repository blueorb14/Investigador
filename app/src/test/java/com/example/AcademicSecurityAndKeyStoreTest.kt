package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.engine.discovery.KeyStoreCipherBackend
import com.example.engine.discovery.OpenAlexKeyReadResult
import com.example.engine.discovery.OpenAlexKeyStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AcademicSecurityAndKeyStoreTest {

    private class FakeCipherBackend(
        var throwOnDecrypt: Exception? = null
    ) : KeyStoreCipherBackend {
        var deleteCalled = false

        override fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> {
            val iv = ByteArray(12) { 7 }
            val cipher = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
            return iv to cipher
        }

        override fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
            throwOnDecrypt?.let { throw it }
            return ciphertext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }

        override fun deleteKeyAliasSafely() {
            deleteCalled = true
        }
    }

    @Test
    fun `keystore saves reads and clears openalex api key`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_openalex_prefs_ok", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val backend = FakeCipherBackend()
        val store = OpenAlexKeyStore(prefs, backend)

        assertTrue(store.readApiKey() is OpenAlexKeyReadResult.Absent)
        assertTrue(store.saveApiKey("my-openalex-key-abc"))
        assertFalse(prefs.getString(OpenAlexKeyStore.KEY_CIPHERTEXT, "").orEmpty().contains("my-openalex-key-abc"))

        val read = store.readApiKey()
        assertTrue(read is OpenAlexKeyReadResult.Present)
        assertEquals("my-openalex-key-abc", (read as OpenAlexKeyReadResult.Present).apiKey)

        store.clearApiKey()
        assertTrue(store.readApiKey() is OpenAlexKeyReadResult.Absent)
        assertTrue(backend.deleteCalled)
    }

    @Test
    fun `keystore recovers safely from missing key or AEADBadTagException without deleting room data`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ResearchRepository(db.researchDao(), db.academicCandidateDao())
            val research = repo.createInitialRecord(
                queryDescription = "Preservar investigación ante fallo de Keystore",
                expectedResults = "Intacta",
                url = "https://example.org/keep-me"
            )

            // Scenario 1: restored orphaned ciphertext + missing Keystore alias
            val prefsMissing = context.getSharedPreferences("test_openalex_missing_alias", Context.MODE_PRIVATE)
            prefsMissing.edit()
                .putString(OpenAlexKeyStore.KEY_IV, Base64.encodeToString(byteArrayOf(1, 2, 3), Base64.NO_WRAP))
                .putString(OpenAlexKeyStore.KEY_CIPHERTEXT, Base64.encodeToString(byteArrayOf(9, 8, 7), Base64.NO_WRAP))
                .commit()
            val missingBackend = FakeCipherBackend(throwOnDecrypt = UnrecoverableKeyException("alias missing"))
            val missingStore = OpenAlexKeyStore(prefsMissing, missingBackend)

            val res1 = missingStore.readApiKey()
            assertTrue(res1 is OpenAlexKeyReadResult.RecoveredCorrupted)
            assertNull(prefsMissing.getString(OpenAlexKeyStore.KEY_CIPHERTEXT, null))
            assertNull(prefsMissing.getString(OpenAlexKeyStore.KEY_IV, null))
            assertTrue(missingBackend.deleteCalled)
            assertNotNull(missingStore.pendingRecoveryWarning())
            assertFalse(missingStore.hasApiKey())

            // Scenario 2: AEADBadTagException on corrupted ciphertext
            val prefsCorrupt = context.getSharedPreferences("test_openalex_bad_tag", Context.MODE_PRIVATE)
            prefsCorrupt.edit()
                .putString(OpenAlexKeyStore.KEY_IV, Base64.encodeToString(byteArrayOf(1, 2, 3), Base64.NO_WRAP))
                .putString(OpenAlexKeyStore.KEY_CIPHERTEXT, Base64.encodeToString(byteArrayOf(4, 5, 6), Base64.NO_WRAP))
                .commit()
            val badTagBackend = FakeCipherBackend(throwOnDecrypt = AEADBadTagException("tag mismatch"))
            val badTagStore = OpenAlexKeyStore(prefsCorrupt, badTagBackend)

            val res2 = badTagStore.readApiKey()
            assertTrue(res2 is OpenAlexKeyReadResult.RecoveredCorrupted)
            assertNull(prefsCorrupt.getString(OpenAlexKeyStore.KEY_CIPHERTEXT, null))
            assertTrue(badTagBackend.deleteCalled)

            // Verify research data in Room is completely untouched!
            val intact = repo.getById(research.id)
            assertNotNull(intact)
            assertEquals("Preservar investigación ante fallo de Keystore", intact!!.queryDescription)
            assertEquals(1, intact.sources.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `xml configs enforce https for academic apis and exclude openalex key from backups`() {
        val networkConfig = File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(networkConfig.contains("api.crossref.org"))
        assertTrue(networkConfig.contains("api.openalex.org"))
        assertTrue(networkConfig.contains("""cleartextTrafficPermitted="false""""))

        val backupRules = File("src/main/res/xml/backup_rules.xml").readText()
        assertTrue(backupRules.contains("research_hub_openalex_key.xml"))

        val dataExtraction = File("src/main/res/xml/data_extraction_rules.xml").readText()
        val count = Regex("research_hub_openalex_key\\.xml").findAll(dataExtraction).count()
        assertEquals(2, count)
    }
}
