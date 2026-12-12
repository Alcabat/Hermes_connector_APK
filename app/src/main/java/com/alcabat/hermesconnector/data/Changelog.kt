package com.alcabat.hermesconnector.data

/** Une version publiée et ses changements, affichés dans Paramètres › Nouveautés. */
data class Release(val version: String, val date: String, val changes: List<String>)

/** Historique des versions, la plus récente en premier. À compléter à chaque version. */
object Changelog {
    val releases = listOf(
        Release(
            "1.16.1", "décembre 2026",
            listOf(
                "Serveurs et agents : l'état de chaque serveur est vérifié une fois à la première ouverture de la page après le lancement (point vert ou rouge sans toucher « Actualiser »).",
                "Paramètres : toucher la version ouvre cette liste des nouveautés.",
            ),
        ),
        Release(
            "1.16.0", "décembre 2026",
            listOf(
                "Nouvelle page Paramètres › Serveurs et agents : une carte par serveur, ses agents en dessous.",
                "Bouton « Actualiser » par serveur : vérifie la connexion, liste les nouveaux agents du serveur et signale ceux qui n'y existent plus.",
                "« Connexion » d'un serveur : adresse, identifiants et tunnel appliqués à tous ses agents ; suppression d'un serveur.",
                "Les « … » du menu de gauche ouvrent la page de l'agent, comme le nom de l'agent dans le chat.",
                "Page de l'agent : réglages de l'agent (nom, raccourcis, raisonnement), retrait de l'agent, accès au serveur.",
                "Les agents API OpenAI ont aussi leur page (modèle, profil Hermes, instructions système).",
                "Fil d'Ariane en haut de chaque écran, parent cliquable.",
            ),
        ),
    )
}
