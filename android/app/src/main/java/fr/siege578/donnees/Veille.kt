package fr.siege578.donnees

import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Heures de vérification : le robot passe une fois par jour, vers 3 h, parfois plus tard. */
private val HEURES = listOf(LocalTime.of(5, 30), LocalTime.of(10, 0), LocalTime.of(12, 0), LocalTime.of(16, 0), LocalTime.of(20, 0))

/** La première heure de vérification après `maintenant`. */
fun prochaineVerification(maintenant: LocalDateTime): LocalDateTime {
    val jour = maintenant.toLocalDate()
    return HEURES.map(jour::atTime).firstOrNull { it > maintenant } ?: jour.plusDays(1).atTime(HEURES.first())
}

/**
 * Décide quand chercher les nouvelles lois en arrière-plan, et lesquelles annoncer.
 * Les lois en attente sont comptées par jour de vote (AAAA-MM-JJ), comme dans [Bilan.attente].
 */
class Veille(private val memoire: Memoire) {
    /** `connues` : lois déjà vues ou annoncées. `annonceLe` : jour de la dernière annonce. */
    @Serializable
    private data class Souvenir(val connues: Map<String, Int> = emptyMap(), val annonceLe: String? = null)

    private var souvenir: Souvenir
        get() = try {
            memoire.texte?.let { FORMAT.decodeFromString<Souvenir>(it) }
        } catch (_: SerializationException) {
            null
        } ?: Souvenir()
        set(valeur) { memoire.texte = FORMAT.encodeToString(valeur) }

    /** Faux la nuit, et jusqu'au lendemain une fois une annonce faite. */
    fun doitVerifier(maintenant: LocalDateTime): Boolean =
        maintenant.toLocalTime() >= HEURES.first() && souvenir.annonceLe != maintenant.toLocalDate().toString()

    /** Ces lois ont été montrées dans l'application. */
    fun retenir(attente: Map<String, Int>) { souvenir = souvenir.copy(connues = attente) }

    /** Nombre de lois à annoncer, le même que dans l'application ; 0 si toutes sont déjà connues. */
    fun aAnnoncer(attente: Map<String, Int>, maintenant: LocalDateTime): Int {
        val avant = souvenir
        if (attente.none { (jour, n) -> n > (avant.connues[jour] ?: 0) }) {
            retenir(attente)
            return 0
        }
        souvenir = Souvenir(attente, maintenant.toLocalDate().toString())
        return attente.values.sum()
    }
}
