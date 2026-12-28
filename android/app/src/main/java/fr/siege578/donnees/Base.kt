package fr.siege578.donnees

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Un scrutin et sa fiche, gardée telle que reçue, avec sa catégorie donnée par l'index. */
@Entity(tableName = "scrutin")
data class ScrutinEntite(
    @PrimaryKey val uid: String,
    val loiId: String,
    val loiTitre: String,
    val date: String,
    val fichier: String,
    val json: String,
) {
    fun lire(): Scrutin = FORMAT.decodeFromString(json)
}

/** `suite` et `disparu` : voir [GroupeInfo]. */
@Entity(tableName = "groupe")
data class GroupeEntite(
    @PrimaryKey val organeRef: String,
    val nom: String,
    val sigle: String,
    val couleur: String,
    val suite: String? = null,
    @ColumnInfo(defaultValue = "0") val disparu: Boolean = false,
)

/** Vote de l'utilisateur. Sans lien imposé avec la fiche : il lui survit toujours. */
@Entity(tableName = "vote")
data class VoteEntite(
    @PrimaryKey val scrutinUid: String, val choix: String, val date: String,
    @ColumnInfo(defaultValue = "0") val favori: Boolean = false,
)

/** Vote de chaque député à un scrutin, gardé tel que reçu. */
@Entity(tableName = "detail")
data class DetailEntite(@PrimaryKey val uid: String, val fichier: String, val json: String) {
    fun lire(): VotesDeputes = FORMAT.decodeFromString(json)
}

@Dao
interface VotesDao {
    @Query("SELECT * FROM scrutin ORDER BY date DESC, uid DESC")
    fun scrutins(): Flow<List<ScrutinEntite>>

    @Query("SELECT * FROM groupe")
    fun groupes(): Flow<List<GroupeEntite>>

    @Query("SELECT * FROM vote ORDER BY scrutinUid")
    fun votes(): Flow<List<VoteEntite>>

    /** De tous les scrutins : les montrer un par un avant le vote de l'utilisateur pourrait l'influencer. */
    @Query("SELECT * FROM detail")
    fun details(): Flow<List<DetailEntite>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireDetails(details: List<DetailEntite>)

    @Query("DELETE FROM detail WHERE uid NOT IN (SELECT uid FROM scrutin)")
    suspend fun retirerDetailsOrphelins()

    @Query("DELETE FROM vote WHERE scrutinUid = :uid")
    suspend fun annulerVote(uid: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireVotes(votes: List<VoteEntite>)

    @Query("SELECT scrutinUid FROM vote WHERE favori")
    suspend fun favoris(): List<String>

    @Query("UPDATE vote SET favori = :favori WHERE scrutinUid = :uid")
    suspend fun marquer(uid: String, favori: Boolean)

    suspend fun voter(vote: VoteEntite) = importer(listOf(vote))

    /** Un vote remplacé reste un favori. */
    @Transaction
    suspend fun importer(votes: List<VoteEntite>) {
        val favoris = favoris().toSet()
        ecrireVotes(votes.map { it.copy(favori = it.favori || it.scrutinUid in favoris) })
    }

    @Query("SELECT * FROM scrutin")
    suspend fun lignes(): List<ScrutinEntite>

    @Query("SELECT uid FROM scrutin")
    suspend fun uids(): List<String>

    @Query("SELECT MAX(date) FROM scrutin")
    suspend fun dernierJour(): String?

    @Query("SELECT fichier FROM scrutin")
    suspend fun fichiers(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireScrutins(scrutins: List<ScrutinEntite>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireGroupes(groupes: List<GroupeEntite>)

    @Query("SELECT uid FROM scrutin WHERE uid NOT IN (SELECT scrutinUid FROM vote)")
    suspend fun uidsSansVote(): List<String>

    @Query("DELETE FROM scrutin WHERE uid = :uid")
    suspend fun retirer(uid: String)

    /** Tout ou rien. Les scrutins sortis de l'index partent, sauf ceux où l'utilisateur a voté. */
    @Transaction
    suspend fun appliquer(
        scrutins: List<ScrutinEntite>, details: List<DetailEntite>, groupes: List<GroupeEntite>, uidsIndex: Set<String>,
    ) {
        ecrireScrutins(scrutins)
        ecrireGroupes(groupes)
        ecrireDetails(details)
        for (uid in uidsSansVote()) if (uid !in uidsIndex) retirer(uid)
        retirerDetailsOrphelins()
    }
}

@Database(
    entities = [ScrutinEntite::class, GroupeEntite::class, VoteEntite::class, DetailEntite::class],
    version = 5,
)
abstract class Base : RoomDatabase() {
    abstract fun votes(): VotesDao

    companion object {
        val DE_1_A_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("DROP TABLE seance")
        }

        /** On vote désormais sur des lois entières : les anciens votes et leurs fiches partent. */
        val DE_2_A_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE debat")
                for (table in listOf("vote", "scrutin", "detail")) db.execSQL("DELETE FROM $table")
            }
        }

        val DE_3_A_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE groupe ADD COLUMN suite TEXT")
                db.execSQL("ALTER TABLE groupe ADD COLUMN disparu INTEGER NOT NULL DEFAULT 0")
            }
        }

        val DE_4_A_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE vote ADD COLUMN favori INTEGER NOT NULL DEFAULT 0")
        }

        fun ouvrir(contexte: Context): Base =
            Room.databaseBuilder(contexte.applicationContext, Base::class.java, "siege578.db")
                .addMigrations(DE_1_A_2, DE_2_A_3, DE_3_A_4, DE_4_A_5).build()
    }
}
