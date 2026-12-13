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
    /** Nombre de tickets restants (carnets t+), ou null si la carte ne le donne pas. */
    val remaining: Int?,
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
        get() = if (route != null && mode != Mode.TRAIN) "${mode.label} · ligne $route" else mode.label

    val subtitle: String
        get() = listOfNotNull(
            type?.replaceFirstChar { it.uppercase() },
            provider,
            if (mode == Mode.TRAIN) route?.let { "ligne n°$it" } else null,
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
                appendLine(t.title + (t.remaining?.let { " — tickets restants : $it" } ?: ""))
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
    private val DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy 'vers' HH:mm")

    private val MODES = mapOf(
        1 to Mode.BUS, 2 to Mode.INTERCITY_BUS, 3 to Mode.METRO, 4 to Mode.TRAM, 5 to Mode.TRAIN, 8 to Mode.PARKING,
    )
    private val EVENT_TYPES = mapOf(
        1 to "validation", 2 to "sortie", 10 to "validation (type 10)", 6 to "validation en correspondance", 7 to "sortie en correspondance",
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

    /**
     * Codes tarif (dans le contrat) des tickets à l'unité chargés sur Navigo Easy, observés sur de vraies cartes.
     * Tous les codes 50xx ont un compteur de tickets restants.
     */
    private val TICKET_TARIFFS = mapOf(
        0x5000L to "Carnet de tickets t+",
        0x5008L to "Tickets Métro-Train-RER",
    )

    private fun tickets(dump: CardDump): List<Ticket> {
        val out = mutableListOf<Ticket>()
        val contracts = dump.records(CalypsoFiles.CONTRACTS)
        val list = dump.records(CalypsoFiles.CONTRACT_LIST).firstOrNull()?.let { En1545Parser.parse(Intercode.CONTRACT_LIST, it) }
        val count = list?.get("Contracts.count")?.toInt() ?: 0

        // Sans liste des contrats, on prend chaque contrat non vide dans l'ordre.
        val entries: List<Pair<Long?, Int>> = if (count > 0) {
            (0 until count).mapNotNull { i ->
                val pointer = list?.get("Contracts[$i].Pointer")?.toInt() ?: return@mapNotNull null
                list["Contracts[$i].Tariff"] to pointer
            }
        } else {
            contracts.withIndex().filter { !it.value.isAllZero() }.map { null to it.index + 1 }
        }

        entries.forEachIndexed { i, (listTariff, pointer) ->
            val record = contracts.getOrNull(pointer - 1)
            val structure = listTariff?.let { ((it shr 4) and 0xFF).toInt() } ?: 0xFF
            val counter = counterFor(dump, pointer)
            val code = listTariff?.let { "Code tarif %04X".format(it) }
            if (record != null && structure == 0xFF) {
                out += describeContractFF(i + 1, record, counter, code)
            } else {
                val details = mutableListOf<String>()
                code?.let { details += it }
                details += "Structure %02X pas encore décodée.".format(structure)
                record?.let { details += "Octets : ${it.toHex()}" }
                counter?.let { details += "Compteur : %06X".format(it) }
                out += Ticket("Titre ${i + 1}", null, details, decoded = false)
            }
        }
        // Les carnets avec des tickets restants d'abord.
        return out.sortedByDescending { (it.remaining ?: 0) > 0 }
    }

    /**
     * Décode un contrat de structure FF.
     * Le compteur des tickets (codes tarif 50xx) tient sur 24 bits : 6 bits pour le nombre de tickets restants,
     * puis 18 bits pour le moment où le dernier ticket a été entamé, en quarts d'heure depuis le début du contrat.
     */
    private fun describeContractFF(index: Int, record: ByteArray, counter: Long?, code: String?): Ticket {
        val c = En1545Parser.parse(Intercode.CONTRACT_FF, record)
        val tariff = c["ContractTariff"]
        val start = c["ContractStartDate"]?.let { En1545Parser.date(it) }
        val isTickets = tariff != null && (tariff shr 8) == 0x50L
        val remaining = if (counter != null && isTickets) (counter shr 18).toInt() else null

        val out = mutableListOf<String>()
        c["ContractSaleDate"]?.let { out += "Acheté le ${En1545Parser.date(it).format(DATE)}" }
        c["ContractPriceAmount"]?.let { out += "Prix : %.2f €".format(Locale.FRANCE, it / 100.0) }
        c["ContractEndDate"]?.let { out += "Valable jusqu'au ${En1545Parser.date(it).format(DATE)}" }
        c["ContractZones"]?.let { out += "Zones : ${zones(it)}" }
        if (remaining != null && counter != null && start != null) {
            val quarters = counter and 0x3FFFF
            if (quarters != 0L) {
                val used = start.atStartOfDay().plusMinutes(quarters * 15)
                out += "Dernier ticket entamé le ${used.format(DATE_TIME)}"
            }
        } else if (counter != null) {
            out += "Compteur : %06X".format(counter)
        }
        code?.let { out += it }
        c.error?.let { out += "(décodage incomplet : $it)" }
        if (out.isEmpty()) out += "Octets : ${record.toHex()}"

        val title = when {
            tariff != null && TICKET_TARIFFS.containsKey(tariff) -> TICKET_TARIFFS.getValue(tariff)
            isTickets -> "Tickets (code %04X)".format(tariff)
            else -> "Titre $index"
        }
        return Ticket(title, remaining, out, decoded = true)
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
