/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

/** Un canal pour échanger des commandes APDU avec la carte (le NFC, ou une fausse carte pour les tests). */
fun interface ApduChannel {
    fun transceive(command: ByteArray): ByteArray
}

/**
 * Un fichier Calypso, lu par son SFI (« Short File Identifier »). [label] : son nom à l'écran (texte de l'app),
 * avec [labelArg] s'il en faut un (numéro du contrat).
 */
data class FileDef(val key: String, val label: Int, val sfi: Int, val maxRecords: Int, val labelArg: Int? = null)

object CalypsoFiles {
    val ICC = FileDef("icc", R.string.file_icc, 0x02, 1)
    val ENVIRONMENT = FileDef("env", R.string.file_env, 0x07, 1)
    val EVENTS = FileDef("events", R.string.file_events, 0x08, 3)
    val CONTRACTS = FileDef("contracts", R.string.file_contracts, 0x09, 4)
    val COUNTERS = FileDef("counters", R.string.file_counters, 0x19, 1)
    val SPECIAL_EVENTS = FileDef("special", R.string.file_special, 0x1D, 3)
    val CONTRACT_LIST = FileDef("contractList", R.string.file_contract_list, 0x1E, 1)
    val CONTRACT_COUNTERS = (1..4).map { FileDef("counter$it", R.string.file_contract_counter, 0x09 + it, 1, it) }

    /** Fichiers lus, par étape de lecture (l'écran « Lecture en cours » affiche ces étapes). */
    val TRIP_FILES = listOf(ICC, ENVIRONMENT, EVENTS, SPECIAL_EVENTS)
    val TICKET_FILES = listOf(CONTRACTS, CONTRACT_LIST)
    val COUNTER_FILES = listOf(COUNTERS) + CONTRACT_COUNTERS

    val ALL: List<FileDef> = TRIP_FILES + TICKET_FILES + COUNTER_FILES
}

/** Étapes de lecture : 1 carte détectée, 2 trajets lus, 3 titres lus, 4 compteurs lus. */
fun interface ReadProgress {
    fun onStep(step: Int)
}

/** Tout ce qu'on a lu sur la carte, sans interprétation. */
class CardDump(
    val tagId: ByteArray?,
    val application: String?,
    val selectResponse: ByteArray?,
    val files: Map<String, List<ByteArray>>,
    val apduLog: List<String>,
    val techs: List<String> = emptyList(),
) {
    fun records(def: FileDef): List<ByteArray> = files[def.key].orEmpty()

    /** Texte simple pour garder la dernière lecture dans le téléphone (stockage privé de l'app). */
    fun toStorage(): String = buildString {
        appendLine("v=1")
        tagId?.let { appendLine("tag=" + it.toHex()) }
        appendLine("techs=" + techs.joinToString(","))
        application?.let { appendLine("app=$it") }
        selectResponse?.let { appendLine("select=" + it.toHex()) }
        for ((key, records) in files) appendLine("file.$key=" + records.joinToString(",") { it.toHex() })
        for (line in apduLog) appendLine("log=$line")
    }

    companion object {
        fun fromStorage(text: String): CardDump? {
            var tag: ByteArray? = null
            var app: String? = null
            var select: ByteArray? = null
            var techs = emptyList<String>()
            val files = LinkedHashMap<String, List<ByteArray>>()
            val log = mutableListOf<String>()
            var valid = false
            try {
                for (line in text.lineSequence()) {
                    val eq = line.indexOf('=')
                    if (eq < 0) continue
                    val key = line.substring(0, eq)
                    val value = line.substring(eq + 1)
                    when {
                        key == "v" -> valid = value == "1"
                        key == "tag" -> tag = value.hexToBytes()
                        key == "techs" -> techs = value.split(',').filter { it.isNotEmpty() }
                        key == "app" -> app = value
                        key == "select" -> select = value.hexToBytes()
                        key.startsWith("file.") -> files[key.removePrefix("file.")] = value.split(',').map { it.hexToBytes() }
                        key == "log" -> log += value
                    }
                }
            } catch (e: NumberFormatException) {
                return null
            }
            return if (valid) CardDump(tag, app, select, files, log, techs) else null
        }
    }
}

/**
 * Lit une carte Calypso en lecture seule.
 * Les seules commandes envoyées sont SELECT (choisir l'application) et READ RECORD (lire un enregistrement) :
 * rien n'est jamais écrit sur la carte.
 */
class CalypsoReader(private val channel: ApduChannel) {

    private val log = mutableListOf<String>()
    private var cla: Int = 0x00

    private class Response(val data: ByteArray, val sw: Int) {
        val ok get() = sw == 0x9000
    }

    private fun send(vararg command: Int): Response = send(bytes(*command))

    private fun send(command: ByteArray): Response {
        var resp = exchange(command)
        // 61xx : la carte a encore xx octets à donner, on les demande avec GET RESPONSE.
        var data = resp.data
        var guard = 0
        while (resp.sw shr 8 == 0x61 && guard++ < 8) {
            resp = exchange(bytes(cla, 0xC0, 0x00, 0x00, resp.sw and 0xFF))
            data += resp.data
        }
        return Response(data, resp.sw)
    }

    private fun exchange(command: ByteArray): Response {
        log += "> " + command.toHex()
        val raw = channel.transceive(command)
        log += "< " + raw.toHex()
        if (raw.size < 2) return Response(ByteArray(0), 0)
        val sw = ((raw[raw.size - 2].toInt() and 0xFF) shl 8) or (raw[raw.size - 1].toInt() and 0xFF)
        return Response(raw.copyOfRange(0, raw.size - 2), sw)
    }

    /** Sélectionne l'application de billettique. Renvoie son nom, ou null si la carte n'est pas Calypso. */
    private fun selectApplication(): Pair<String, ByteArray>? {
        val aids = listOf(
            "1TIC.ICA" to "315449432E494341",
            "Calypso A0000004040125090101" to "A0000004040125090101",
        )
        for (c in listOf(0x00, 0x94)) {
            for ((name, aid) in aids) {
                val aidBytes = aid.hexToBytes()
                val r = send(bytes(c, 0xA4, 0x04, 0x00, aidBytes.size) + aidBytes + bytes(0x00))
                if (r.ok) {
                    cla = c
                    return name to r.data
                }
            }
        }
        // Anciennes cartes : sélection du répertoire 2000 par son identifiant.
        for (cmd in listOf(bytes(0x94, 0xA4, 0x00, 0x00, 0x02, 0x20, 0x00), bytes(0x00, 0xA4, 0x00, 0x00, 0x02, 0x20, 0x00, 0x00))) {
            val r = send(cmd)
            if (r.ok) {
                cla = cmd[0].toInt() and 0xFF
                return "Répertoire 2000" to r.data
            }
        }
        return null
    }

    /** Lit un enregistrement (numéroté à partir de 1). Renvoie null s'il n'existe pas. */
    private fun readRecord(sfi: Int, record: Int): ByteArray? {
        var le = 0x1D // les enregistrements Calypso font 29 octets
        repeat(4) {
            val r = send(cla, 0xB2, record, (sfi shl 3) or 0x04, le)
            when {
                r.ok -> return r.data
                r.sw shr 8 == 0x6C -> le = r.sw and 0xFF       // « mauvaise longueur, essaie xx »
                r.sw == 0x6700 && le != 0 -> le = 0x00           // « longueur incorrecte »
                r.sw == 0x6E00 && cla == 0x00 -> cla = 0x94      // « classe non supportée »
                else -> return null
            }
        }
        return null
    }

    fun readAll(tagId: ByteArray?, techs: List<String> = emptyList(), progress: ReadProgress? = null): CardDump {
        val app = selectApplication()
        val files = LinkedHashMap<String, List<ByteArray>>()
        if (app != null) {
            progress?.onStep(1)
            val groups = listOf(CalypsoFiles.TRIP_FILES, CalypsoFiles.TICKET_FILES, CalypsoFiles.COUNTER_FILES)
            groups.forEachIndexed { index, group ->
                for (def in group) {
                    val records = mutableListOf<ByteArray>()
                    for (n in 1..def.maxRecords) {
                        records += readRecord(def.sfi, n) ?: break
                    }
                    if (records.isNotEmpty()) files[def.key] = records
                }
                progress?.onStep(index + 2)
            }
        }
        return CardDump(tagId, app?.first, app?.second, files, log.toList(), techs)
    }
}

fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it.toInt() and 0xFF) }

fun String.hexToBytes(): ByteArray {
    val clean = filter { !it.isWhitespace() }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

fun ByteArray.isAllZero(): Boolean = all { it.toInt() == 0 }
