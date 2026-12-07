/*
 * Ticketoscope — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs de Ticketoscope
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Informations générales de la carte. */
data class CardInfo(
    val network: String?,
    val isIleDeFrance: Boolean,
    val validUntil: LocalDate?,
    val chipNumber: String?,
    val chipHex: String?,
    val nfcId: String?,
    val application: String?,
)

/** Un titre de transport chargé sur la carte. */
data class Ticket(
    val title: String,
    val counter: Long?,
    val details: List<String>,
    val decoded: Boolean,
)

enum class Mode(val label: String) {
    BUS("Bus"), INTERCITY_BUS("Bus interurbain"), METRO("Métro"), TRAM("Tramway"),
    TRAIN("Train / RER"), PARKING("Parking"), OTHER("Transport"),
}

/** Une validation enregistrée sur la carte. */
data class Trip(
    val dateTime: LocalDateTime,
    val mode: Mode,
    val type: String?,
    val provider: String?,
    val route: Long?,
    val location: Long?,
    val vehicle: Long?,
) {
    val title: String
        get() = if (route != null && mode != Mode.METRO && mode != Mode.TRAIN) "${mode.label} · ligne $route" else mode.label

    val subtitle: String
        get() = listOfNotNull(
            type?.replaceFirstChar { it.uppercase() },
            provider,
            if (mode == Mode.METRO || mode == Mode.TRAIN) route?.let { "ligne n°$it" } else null,
            location?.takeIf { it != 0L }?.let { "lieu n°$it" },
            vehicle?.let { "véhicule n°$it" },
        ).joinToString(" · ")
}

/** Les enregistrements bruts d'un fichier de la carte. */
data class RawFile(val label: String, val sfi: Int, val records: List<ByteArray>)

/** Tout ce que l'app affiche après une lecture. */
class CardSummary(
    val recognized: Boolean,
    val techs: List<String>,
    val info: CardInfo,
    val tickets: List<Ticket>,
    val trips: List<Trip>,
    val rawFiles: List<RawFile>,
    val selectResponse: ByteArray?,
    val apduLog: List<String>,
) {
    /** Version texte complète, pour copier ou partager. */
    fun asText(): String = buildString {
        val date = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        val dateTime = DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH:mm")
        appendLine("== Carte ==")
        if (!recognized) appendLine("Carte non reconnue (pas d'application Calypso)")
        info.network?.let { appendLine("Réseau : $it") }
        info.validUntil?.let { appendLine("Valable jusqu'au : ${it.format(date)}") }
        info.chipHex?.let { appendLine("N° de série de la puce : $it (${info.chipNumber})") }
        info.nfcId?.let { appendLine("Identifiant NFC : $it") }
        if (techs.isNotEmpty()) appendLine("Technologies : ${techs.joinToString(", ")}")
        info.application?.let { appendLine("Application : $it") }
        appendLine()
        if (recognized) {
            appendLine("== Titres chargés ==")
            if (tickets.isEmpty()) appendLine("Aucun titre trouvé.")
            for (t in tickets) {
                appendLine(t.title + (t.counter?.let { " — compteur : $it" } ?: ""))
                t.details.forEach { appendLine("   $it") }
            }
            appendLine()
            appendLine("== Derniers trajets ==")
            if (trips.isEmpty()) appendLine("Aucune validation enregistrée.")
            for (trip in trips) appendLine("${trip.dateTime.format(dateTime)} — ${trip.title} — ${trip.subtitle}")
            appendLine()
        }
        appendLine("== Données brutes ==")
        selectResponse?.let { appendLine("Réponse SELECT : ${it.toHex()}") }
        for (f in rawFiles) {
            f.records.forEachIndexed { i, rec ->
                appendLine("%s (SFI %02X) enr. %d : %s".format(f.label, f.sfi, i + 1, rec.toHex()))
            }
        }
        appendLine()
        appendLine("== Échanges avec la carte ==")
        apduLog.forEach { appendLine(it) }
    }
}

/** Transforme les données brutes de la carte en informations lisibles. */
object CardAnalyzer {

    private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    private val MODES = mapOf(
        1 to Mode.BUS, 2 to Mode.INTERCITY_BUS, 3 to Mode.METRO, 4 to Mode.TRAM, 5 to Mode.TRAIN, 8 to Mode.PARKING,
    )
    private val EVENT_TYPES = mapOf(
        1 to "validation", 2 to "sortie", 6 to "validation en correspondance", 7 to "sortie en correspondance",
    )
    private val PROVIDERS = mapOf(2 to "SNCF", 3 to "RATP")

    fun analyze(dump: CardDump): CardSummary {
        val recognized = dump.application != null
        return CardSummary(
            recognized = recognized,
            techs = dump.techs,
            info = cardInfo(dump),
            tickets = if (recognized) tickets(dump) else emptyList(),
            trips = if (recognized) trips(dump) else emptyList(),
            rawFiles = CalypsoFiles.ALL.mapNotNull { def ->
                dump.records(def).takeIf { it.isNotEmpty() }?.let { RawFile(def.label, def.sfi, it) }
            },
            selectResponse = dump.selectResponse,
            apduLog = dump.apduLog,
        )
    }

    // ---------- Carte ----------

    private fun cardInfo(dump: CardDump): CardInfo {
        val env = dump.records(CalypsoFiles.ENVIRONMENT).firstOrNull()?.let { En1545Parser.parse(Intercode.ENVIRONMENT, it) }
        val networkId = env?.get("EnvNetworkId")
        val networkHex = networkId?.let { "%06X".format(it) }
        val idf = networkHex == "250901"
        val serial = serialFromFci(dump.selectResponse)
        return CardInfo(
            network = networkHex?.let { if (idf) "Île-de-France ($it)" else it },
            isIleDeFrance = idf,
            validUntil = env?.get("EnvApplicationValidityEndDate")?.let { En1545Parser.date(it) },
            chipNumber = serial?.let { s -> s.takeLast(4).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }.toString() },
            chipHex = serial?.toHex(),
            nfcId = dump.tagId?.toHex(),
            application = dump.application,
        )
    }

    /** Dans la réponse au SELECT, le numéro de série Calypso est rangé sous l'étiquette C7 (8 octets). */
    private fun serialFromFci(fci: ByteArray?): ByteArray? {
        if (fci == null) return null
        for (i in 0 until fci.size - 9) {
            if (fci[i] == 0xC7.toByte() && fci[i + 1] == 0x08.toByte()) return fci.copyOfRange(i + 2, i + 10)
        }
        return null
    }

    // ---------- Titres ----------

    private fun tickets(dump: CardDump): List<Ticket> {
        val out = mutableListOf<Ticket>()
        val contracts = dump.records(CalypsoFiles.CONTRACTS)
        val list = dump.records(CalypsoFiles.CONTRACT_LIST).firstOrNull()?.let { En1545Parser.parse(Intercode.CONTRACT_LIST, it) }
        val count = list?.get("Contracts.count")?.toInt() ?: 0

        if (count > 0) {
            for (i in 0 until count) {
                val tariff = list?.get("Contracts[$i].Tariff")
                val pointer = list?.get("Contracts[$i].Pointer")?.toInt()
                val title = "Titre ${i + 1}" + (tariff?.let { " · code %04X".format(it) } ?: "")
                val record = pointer?.let { contracts.getOrNull(it - 1) }
                val structure = tariff?.let { ((it shr 4) and 0xFF).toInt() }
                val counter = pointer?.let { counterFor(dump, it) }
                if (record != null && structure == 0xFF) {
                    out += Ticket(title, counter, describeContractFF(record), decoded = true)
                } else {
                    val details = mutableListOf<String>()
                    structure?.let { details += "Structure %02X pas encore décodée.".format(it) }
                    record?.let { details += "Octets : ${it.toHex()}" }
                    out += Ticket(title, counter, details, decoded = false)
                }
            }
        } else {
            contracts.forEachIndexed { i, rec ->
                if (!rec.isAllZero()) {
                    out += Ticket("Contrat ${i + 1}", counterFor(dump, i + 1), listOf("Octets : ${rec.toHex()}"), decoded = false)
                }
            }
        }

        val globalCounters = dump.records(CalypsoFiles.COUNTERS).firstOrNull()?.let { counters(it) }.orEmpty()
        if (globalCounters.isNotEmpty()) {
            out += Ticket(
                "Compteurs de la carte",
                null,
                globalCounters.map { (n, v) -> "Compteur $n = $v" },
                decoded = true,
            )
        }
        return out
    }

    private fun describeContractFF(record: ByteArray): List<String> {
        val c = En1545Parser.parse(Intercode.CONTRACT_FF, record)
        val out = mutableListOf<String>()
        c["ContractStartDate"]?.let { out += "Début : ${En1545Parser.date(it).format(DATE)}" }
        c["ContractEndDate"]?.let { out += "Fin : ${En1545Parser.date(it).format(DATE)}" }
        c["ContractPriceAmount"]?.let { out += "Prix : %.2f €".format(Locale.FRANCE, it / 100.0) }
        c["ContractZones"]?.let { out += "Zones : ${zones(it)}" }
        c["ContractJourneys"]?.let { out += "Trajets : $it" }
        c["ContractSaleDate"]?.let { out += "Vendu le : ${En1545Parser.date(it).format(DATE)}" }
        c["ContractStatus"]?.let { out += "Statut : %02X".format(it) }
        c.error?.let { out += "(décodage incomplet : $it)" }
        if (out.isEmpty()) out += "Octets : ${record.toHex()}"
        return out
    }

    private fun zones(mask: Long): String {
        val z = (1..8).filter { (mask shr (it - 1)) and 1L == 1L }
        return if (z.isEmpty()) "?" else "${z.first()} à ${z.last()}"
    }

    private fun counterFor(dump: CardDump, contractPointer: Int): Long? {
        val def = CalypsoFiles.CONTRACT_COUNTERS.getOrNull(contractPointer - 1) ?: return null
        val rec = dump.records(def).firstOrNull() ?: return null
        if (rec.size < 3) return null
        return threeBytes(rec, 0)
    }

    /** Un enregistrement de compteurs contient des valeurs de 3 octets à la suite. */
    private fun counters(rec: ByteArray): List<Pair<Int, Long>> =
        (0 until rec.size / 3).map { it + 1 to threeBytes(rec, it * 3) }.filter { it.second != 0L }

    private fun threeBytes(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 16) or ((b[off + 1].toLong() and 0xFF) shl 8) or (b[off + 2].toLong() and 0xFF)

    // ---------- Trajets ----------

    private fun trips(dump: CardDump): List<Trip> {
        val events = dump.records(CalypsoFiles.EVENTS) + dump.records(CalypsoFiles.SPECIAL_EVENTS)
        return events.asSequence()
            .filter { !it.isAllZero() }
            .map { En1545Parser.parse(Intercode.EVENT, it) }
            .filter { (it["EventDate"] ?: 0L) != 0L }
            .map { e ->
                val code = e["EventCode"]?.toInt()
                Trip(
                    dateTime = En1545Parser.date(e["EventDate"] ?: 0).atTime(En1545Parser.time(e["EventTime"] ?: 0)),
                    mode = code?.let { MODES[it shr 4] } ?: Mode.OTHER,
                    type = code?.let { EVENT_TYPES[it and 0x0F] ?: "événement ${it and 0x0F}" },
                    provider = e["EventServiceProvider"]?.toInt()?.let { PROVIDERS[it] ?: "opérateur n°$it" },
                    route = e["EventRouteNumber"],
                    location = e["EventLocationId"],
                    vehicle = e["EventVehicleId"],
                )
            }
            .sortedByDescending { it.dateTime }
            .toList()
    }
}

/** Découpe des octets en lignes de 16, par groupes de 4, pour l'affichage. */
fun ByteArray.toHexLines(): List<String> =
    toList().chunked(16).map { line -> line.chunked(4).joinToString(" ") { g -> g.toByteArray().toHex() } }
