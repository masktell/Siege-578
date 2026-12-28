package fr.siege578.donnees

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BaseTest {
    @Test
    fun `les votes de la version 3 survivent a la mise a jour`() {
        val contexte = ApplicationProvider.getApplicationContext<Context>()
        val chemin = contexte.getDatabasePath("siege578.db").apply { parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/fr.siege578.donnees.Base/3.json").readText())
            .jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(chemin, null).use { db ->
            for (table in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val nom = table.getValue("tableName").jsonPrimitive.content
                db.execSQL(table.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", nom))
            }
            for (ordre in schema.getValue("setupQueries").jsonArray) db.execSQL(ordre.jsonPrimitive.content)
            db.execSQL("INSERT INTO vote VALUES ('V1', 'pour', '2026-12-20')")
            db.execSQL("INSERT INTO groupe VALUES ('PO1', 'Alpha', 'A', '#111111')")
            db.version = 3
        }
        val base = Base.ouvrir(contexte)
        runBlocking {
            assertEquals(listOf(VoteEntite("V1", "pour", "2026-12-20")), base.votes().votes().first())
            base.votes().marquer("V1", true)
            base.votes().voter(VoteEntite("V1", "contre", "2026-12-21")) // changer d'avis garde le favori
            assertEquals(listOf(VoteEntite("V1", "contre", "2026-12-21", favori = true)), base.votes().votes().first())
            assertEquals(listOf(GroupeEntite("PO1", "Alpha", "A", "#111111")), base.votes().groupes().first())
        }
        base.close()
    }
}
