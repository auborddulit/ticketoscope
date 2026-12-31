/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

/** Une lecture dont les identifiants ont été effacés, et le nombre de contrats qu'on n'a pas pu nettoyer. */
class Anonymized(val dump: CardDump, val unknownContracts: Int)

/**
 * Prépare une lecture à partager sans identifier la carte ni son porteur.
 *
 * Effacé (mis à zéro) : identifiant NFC, numéro de série de la puce, fichier ICC (puce) en entier,
 * numéros de série et de client des contrats, numéros de série des validations, identifiant d'agent,
 * signatures (authentifiants), et le contenu des réponses du journal d'échanges.
 *
 * Conservé, car il sert à améliorer le décodage : réseau, dates, titres, prix, compteurs,
 * lignes et lieux des validations. Ces trajets peuvent donc révéler des habitudes de déplacement.
 */
object Anonymizer {

    private val ENV_FIELDS = setOf("EnvAuthenticator")
    private val EVENT_FIELDS = setOf("EventSerialNumber", "EventEmployee", "EventAuthenticator")
    private val CONTRACT_FIELDS = setOf(
        "ContractSerialNumber", "ContractCustomerNumber", "ContractSaleAgent", "ContractAuthenticator",
    )

    fun anonymize(dump: CardDump): Anonymized {
        val files = LinkedHashMap<String, List<ByteArray>>()
        var unknown = 0

        // Structure de chaque contrat d'après la liste des contrats (FF = la plus courante, décodée).
        val list = dump.records(CalypsoFiles.CONTRACT_LIST).firstOrNull()?.let { En1545Parser.parse(Intercode.CONTRACT_LIST, it) }
        val count = list?.get("Contracts.count")?.toInt() ?: 0
        val structureByPointer = HashMap<Int, Int>()
        for (i in 0 until count) {
            val pointer = list?.get("Contracts[$i].Pointer")?.toInt() ?: continue
            val tariff = list["Contracts[$i].Tariff"] ?: continue
            structureByPointer[pointer] = ((tariff shr 4) and 0xFF).toInt()
        }

        for ((key, records) in dump.files) {
            files[key] = when (key) {
                CalypsoFiles.ICC.key -> records.map { ByteArray(it.size) }
                CalypsoFiles.ENVIRONMENT.key -> records.map { mask(Intercode.ENVIRONMENT, it, ENV_FIELDS) }
                CalypsoFiles.EVENTS.key, CalypsoFiles.SPECIAL_EVENTS.key ->
                    records.map { if (it.isAllZero()) it else mask(Intercode.EVENT, it, EVENT_FIELDS) }
                CalypsoFiles.CONTRACTS.key -> records.mapIndexed { index, record ->
                    val structure = if (count > 0) structureByPointer[index + 1] else 0xFF
                    when {
                        record.isAllZero() -> record
                        structure == 0xFF -> mask(Intercode.CONTRACT_FF, record, CONTRACT_FIELDS)
                        else -> record.also { unknown++ }
                    }
                }
                else -> records
            }
        }

        val anonymous = CardDump(
            tagId = dump.tagId?.let { ByteArray(it.size) },
            application = dump.application,
            selectResponse = dump.selectResponse?.let { maskSerial(it) },
            files = files,
            apduLog = dump.apduLog.map { hideResponse(it) },
            techs = dump.techs,
        )
        return Anonymized(anonymous, unknown)
    }

    /** Met à zéro les champs [names] de [record] (positions mesurées en bits). */
    private fun mask(def: En1545, record: ByteArray, names: Set<String>): ByteArray {
        val out = record.copyOf()
        for ((name, range) in En1545Parser.ranges(def, record)) {
            if (name !in names) continue
            for (bit in range) out[bit / 8] = (out[bit / 8].toInt() and (0x80 shr (bit % 8)).inv()).toByte()
        }
        return out
    }

    /** Dans la réponse au SELECT, le numéro de série Calypso suit l'étiquette C7 08. */
    private fun maskSerial(fci: ByteArray): ByteArray {
        val out = fci.copyOf()
        for (i in 0 until out.size - 9) {
            if (out[i] == 0xC7.toByte() && out[i + 1] == 0x08.toByte()) {
                for (j in i + 2 until i + 10) out[j] = 0
                break
            }
        }
        return out
    }

    /** Garde les commandes envoyées, et pour les réponses seulement leur taille et leur code d'état. */
    private fun hideResponse(line: String): String {
        if (!line.startsWith("< ")) return line
        val hex = line.removePrefix("< ")
        val size = hex.length / 2
        return if (size < 2) line else "< [${size - 2}] " + hex.takeLast(4)
    }
}
