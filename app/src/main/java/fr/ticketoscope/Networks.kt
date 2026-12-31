/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

/**
 * Identifiants de réseau Intercode (24 bits : pays 0x250 = France, puis le réseau) et leur nom.
 * Source : la table du projet libre Metrodroid. Seul 0x250901 (Navigo) est vérifié sur une vraie carte ici.
 */
object FrenchNetworks {
    const val NAVIGO = 0x250901L

    private val NAMES = mapOf(
        0x250000L to "Pass Pass",
        0x250064L to "TaM (Montpellier)",
        0x250502L to "OùRA",
        NAVIGO to "Navigo",
        0x250908L to "Korrigo",
        0x250916L to "Tisséo",
        0x250920L to "Envibus",
        0x250921L to "TransGironde",
    )

    fun name(networkId: Long): String? = NAMES[networkId]
}
