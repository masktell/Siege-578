package fr.siege578.donnees

import android.content.Context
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

@Entity(tableName = "groupe")
data class GroupeEntite(@PrimaryKey val organeRef: String, val nom: String, val sigle: String, val couleur: String)

/** Vote de l'utilisateur. Sans lien imposé avec la fiche : il lui survit toujours. */
@Entity(tableName = "vote")
data class VoteEntite(@PrimaryKey val scrutinUid: String, val choix: String, val date: String)

/** Vote de chaque député à un scrutin, gardé tel que reçu. */
@Entity(tableName = "detail")
data class DetailEntite(@PrimaryKey val uid: String, val fichier: String, val json: String) {
    fun lire(): VotesDeputes = FORMAT.decodeFromString(json)
}

/** Compte rendu d'une séance, gardé tel que reçu. */
@Entity(tableName = "seance")
data class SeanceEntite(@PrimaryKey val fichier: String, val json: String) {
    fun lire(): Seance = FORMAT.decodeFromString(json)
}

/** Place du débat d'un scrutin dans sa séance, fin exclue ; nulle si elle n'est pas connue. */
@Entity(tableName = "debat")
data class DebatEntite(@PrimaryKey val uid: String, val fichier: String, val debut: Int?, val fin: Int?)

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

    @Query("SELECT fichier FROM detail")
    suspend fun fichiersDetails(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireDetails(details: List<DetailEntite>)

    @Query("DELETE FROM detail WHERE uid NOT IN (SELECT uid FROM scrutin)")
    suspend fun retirerDetailsOrphelins()

    @Query("SELECT * FROM debat")
    fun debats(): Flow<List<DebatEntite>>

    @Query("SELECT * FROM debat WHERE uid = :uid")
    suspend fun debat(uid: String): DebatEntite?

    @Query("SELECT * FROM seance WHERE fichier = :fichier")
    suspend fun seance(fichier: String): SeanceEntite?

    @Query("SELECT fichier FROM seance")
    suspend fun fichiersSeances(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireSeances(seances: List<SeanceEntite>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ecrireDebats(debats: List<DebatEntite>)

    @Query("DELETE FROM debat WHERE uid NOT IN (SELECT uid FROM scrutin)")
    suspend fun retirerDebatsOrphelins()

    @Query("DELETE FROM seance WHERE fichier NOT IN (SELECT fichier FROM debat)")
    suspend fun retirerSeancesOrphelines()

    @Query("DELETE FROM vote WHERE scrutinUid = :uid")
    suspend fun annulerVote(uid: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun voter(vote: VoteEntite)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun importer(votes: List<VoteEntite>)

    @Query("SELECT * FROM scrutin")
    suspend fun lignes(): List<ScrutinEntite>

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
        scrutins: List<ScrutinEntite>, details: List<DetailEntite>, seances: List<SeanceEntite>, debats: List<DebatEntite>,
        groupes: List<GroupeEntite>, uidsIndex: Set<String>,
    ) {
        ecrireScrutins(scrutins)
        ecrireGroupes(groupes)
        ecrireDetails(details)
        ecrireSeances(seances)
        ecrireDebats(debats)
        for (uid in uidsSansVote()) if (uid !in uidsIndex) retirer(uid)
        retirerDetailsOrphelins()
        retirerDebatsOrphelins()
        retirerSeancesOrphelines()
    }
}

@Database(
    entities = [
        ScrutinEntite::class, GroupeEntite::class, VoteEntite::class, DetailEntite::class,
        SeanceEntite::class, DebatEntite::class,
    ],
    version = 1,
)
abstract class Base : RoomDatabase() {
    abstract fun votes(): VotesDao

    companion object {
        fun ouvrir(contexte: Context): Base =
            Room.databaseBuilder(contexte.applicationContext, Base::class.java, "siege578.db").build()
    }
}
