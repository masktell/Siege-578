package fr.siege578.donnees

import java.time.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Première heure de vérification : le robot commence à 3 h. */
private const val PREMIERE_HEURE = 5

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
        maintenant.hour >= PREMIERE_HEURE && souvenir.annonceLe != maintenant.toLocalDate().toString()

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
