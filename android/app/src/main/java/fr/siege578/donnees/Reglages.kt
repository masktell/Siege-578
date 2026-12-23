package fr.siege578.donnees

import android.content.Context
import androidx.core.content.edit

interface Reglages {
    /** Lien de lecture saisi par l'utilisateur. Il reste sur le téléphone : ni sauvegarde, ni export, ni journal. */
    var lien: String?
}

class ReglagesTelephone(contexte: Context) : Reglages {
    private val fichier = contexte.applicationContext.getSharedPreferences("reglages", Context.MODE_PRIVATE)

    override var lien: String?
        get() = fichier.getString("lien", null)
        set(valeur) = fichier.edit { putString("lien", valeur) }
}
