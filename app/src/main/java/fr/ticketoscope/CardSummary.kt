/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.content.res.Resources
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Informations générales de la carte. */
data class CardInfo(
    val network: String?,
    /** Nom du réseau quand on le connaît (hors Île-de-France, traitée à part). */
    val networkName: String?,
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

/** Le mode de transport d'une validation ; [label] : son nom (texte de l'app). */
enum class Mode(val label: Int) {
    BUS(R.string.mode_bus), INTERCITY_BUS(R.string.mode_intercity_bus), METRO(R.string.mode_metro), TRAM(R.string.mode_tram),
    TRAIN(R.string.mode_train), PARKING(R.string.mode_parking), OTHER(R.string.mode_other),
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
    fun title(r: Resources): String =
        if (route != null && mode != Mode.TRAIN) r.getString(R.string.trip_line, r.getString(mode.label), route.toString())
        else r.getString(mode.label)

    fun subtitle(r: Resources): String = listOfNotNull(
        type?.replaceFirstChar { it.uppercase() },
        provider,
        if (mode == Mode.TRAIN) route?.let { r.getString(R.string.trip_route, it.toString()) } else null,
        location?.takeIf { it != 0L }?.let { r.getString(R.string.trip_location, it.toString()) },
        vehicle?.let { r.getString(R.string.trip_vehicle, it.toString()) },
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
    /** La lecture d'origine, pour pouvoir en tirer une version anonymisée. */
    val dump: CardDump,
) {
    /** Comme [asText], mais sans identifiant de carte ni de porteur (voir [Anonymizer]). */
    fun anonymizedText(r: Resources): String {
        val anonymous = Anonymizer.anonymize(dump)
        val body = CardAnalyzer.analyze(anonymous.dump, r).asText(r)
        val unknown = if (anonymous.unknownContracts > 0) r.getString(R.string.anon_unknown, anonymous.unknownContracts) + "\n" else ""
        return r.getString(R.string.anon_header) + "\n" + unknown + "\n" + body
    }

    /** Version texte complète, pour copier ou partager, dans la langue de l'app. */
    fun asText(r: Resources): String = buildString {
        val date = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        val hour = DateTimeFormatter.ofPattern("HH:mm")
        appendLine(r.getString(R.string.txt_card))
        if (!recognized) appendLine(r.getString(R.string.txt_unknown))
        info.network?.let { appendLine(r.getString(R.string.txt_network, it)) }
        info.validUntil?.let { appendLine(r.getString(R.string.txt_valid, it.format(date))) }
        info.chipHex?.let { appendLine(r.getString(R.string.txt_serial, it, info.chipNumber ?: "?")) }
        info.nfcId?.let { appendLine(r.getString(R.string.txt_nfc, it)) }
        if (techs.isNotEmpty()) appendLine(r.getString(R.string.txt_techs, techs.joinToString(", ")))
        info.application?.let { appendLine(r.getString(R.string.txt_app, it)) }
        appendLine()
        if (recognized) {
            appendLine(r.getString(R.string.txt_tickets))
            if (tickets.isEmpty()) appendLine(r.getString(R.string.txt_no_ticket))
            for (t in tickets) {
                appendLine(t.title + (t.remaining?.let { " — " + r.getString(R.string.txt_left, it) } ?: ""))
                t.details.forEach { appendLine("   $it") }
            }
            appendLine()
            appendLine(r.getString(R.string.txt_trips))
            if (trips.isEmpty()) appendLine(r.getString(R.string.no_trip))
            for (trip in trips) {
                val at = r.getString(R.string.day_at_time, trip.dateTime.format(date), trip.dateTime.format(hour))
                appendLine("$at — ${trip.title(r)} — ${trip.subtitle(r)}")
            }
            appendLine()
        }
        appendLine(r.getString(R.string.txt_raw))
        selectResponse?.let { appendLine(r.getString(R.string.txt_select, it.toHex())) }
        for (f in rawFiles) {
            f.records.forEachIndexed { i, rec ->
                appendLine(r.getString(R.string.txt_record, f.label, "%02X".format(f.sfi), i + 1, rec.toHex()))
            }
        }
        appendLine()
        appendLine(r.getString(R.string.txt_exchanges))
        apduLog.forEach { appendLine(it) }
    }
}

/** Transforme les données brutes de la carte en informations lisibles, dans la langue de l'app. */
object CardAnalyzer {

    private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val HOUR = DateTimeFormatter.ofPattern("HH:mm")

    private val MODES = mapOf(
        1 to Mode.BUS, 2 to Mode.INTERCITY_BUS, 3 to Mode.METRO, 4 to Mode.TRAM, 5 to Mode.TRAIN, 8 to Mode.PARKING,
    )
    private val EVENT_TYPES = mapOf(
        1 to R.string.event_validation, 2 to R.string.event_exit, 10 to R.string.event_validation_10,
        6 to R.string.event_transfer, 7 to R.string.event_transfer_exit,
    )
    private val PROVIDERS = mapOf(2 to "SNCF", 3 to "RATP")

    /** [r] : les textes de l'app, dans sa langue. */
    fun analyze(dump: CardDump, r: Resources): CardSummary {
        val recognized = dump.application != null
        return CardSummary(
            recognized = recognized,
            techs = dump.techs,
            info = cardInfo(dump, r),
            tickets = if (recognized) tickets(dump, r) else emptyList(),
            trips = if (recognized) trips(dump, r) else emptyList(),
            rawFiles = CalypsoFiles.ALL.mapNotNull { def ->
                dump.records(def).takeIf { it.isNotEmpty() }?.let {
                    val label = if (def.labelArg != null) r.getString(def.label, def.labelArg) else r.getString(def.label)
                    RawFile(label, def.sfi, it)
                }
            },
            selectResponse = dump.selectResponse,
            apduLog = dump.apduLog,
            dump = dump,
        )
    }

    // ---------- Carte ----------

    private fun cardInfo(dump: CardDump, r: Resources): CardInfo {
        val env = dump.records(CalypsoFiles.ENVIRONMENT).firstOrNull()?.let { En1545Parser.parse(Intercode.ENVIRONMENT, it) }
        val networkId = env?.get("EnvNetworkId")
        val networkHex = networkId?.let { "%06X".format(it) }
        val idf = networkId == FrenchNetworks.NAVIGO
        val knownName = networkId?.let { FrenchNetworks.name(it) }?.takeIf { !idf }
        val serial = serialFromFci(dump.selectResponse)
        return CardInfo(
            network = networkHex?.let { if (idf) r.getString(R.string.network_idf, it) else if (knownName != null) "$knownName ($it)" else it },
            networkName = knownName,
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
        0x5000L to R.string.tariff_tplus,
        0x5008L to R.string.tariff_mtr,
    )

    private fun tickets(dump: CardDump, r: Resources): List<Ticket> {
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
            val code = listTariff?.let { r.getString(R.string.tariff_code, "%04X".format(it)) }
            if (record != null && structure == 0xFF) {
                out += describeContractFF(i + 1, record, counter, code, r)
            } else {
                val details = mutableListOf<String>()
                code?.let { details += it }
                details += r.getString(R.string.structure_undecoded, "%02X".format(structure))
                record?.let { details += r.getString(R.string.bytes, it.toHex()) }
                counter?.let { details += r.getString(R.string.counter, "%06X".format(it)) }
                out += Ticket(r.getString(R.string.ticket_n, i + 1), null, details, decoded = false)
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
    private fun describeContractFF(index: Int, record: ByteArray, counter: Long?, code: String?, r: Resources): Ticket {
        val c = En1545Parser.parse(Intercode.CONTRACT_FF, record)
        val tariff = c["ContractTariff"]
        val start = c["ContractStartDate"]?.let { En1545Parser.date(it) }
        val isTickets = tariff != null && (tariff shr 8) == 0x50L
        val remaining = if (counter != null && isTickets) (counter shr 18).toInt() else null
        val locale: Locale = r.configuration.locales[0] ?: Locale.FRANCE

        val out = mutableListOf<String>()
        c["ContractSaleDate"]?.let { out += r.getString(R.string.bought_on, En1545Parser.date(it).format(DATE)) }
        c["ContractPriceAmount"]?.let { out += r.getString(R.string.price, "%.2f €".format(locale, it / 100.0)) }
        c["ContractEndDate"]?.let { out += r.getString(R.string.valid_until_date, En1545Parser.date(it).format(DATE)) }
        c["ContractZones"]?.let { out += r.getString(R.string.zones, zones(it, r)) }
        if (remaining != null && counter != null && start != null) {
            val quarters = counter and 0x3FFFF
            if (quarters != 0L) {
                val used = start.atStartOfDay().plusMinutes(quarters * 15)
                out += r.getString(R.string.last_used, used.format(DATE), used.format(HOUR))
            }
        } else if (counter != null) {
            out += r.getString(R.string.counter, "%06X".format(counter))
        }
        code?.let { out += it }
        c.error?.let { out += r.getString(R.string.incomplete, it) }
        if (out.isEmpty()) out += r.getString(R.string.bytes, record.toHex())

        val title = when {
            tariff != null && TICKET_TARIFFS.containsKey(tariff) -> r.getString(TICKET_TARIFFS.getValue(tariff))
            isTickets -> r.getString(R.string.tickets_code, "%04X".format(tariff))
            else -> r.getString(R.string.ticket_n, index)
        }
        return Ticket(title, remaining, out, decoded = true)
    }

    private fun zones(mask: Long, r: Resources): String {
        val z = (1..8).filter { (mask shr (it - 1)) and 1L == 1L }
        return if (z.isEmpty()) "?" else r.getString(R.string.zones_range, z.first(), z.last())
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

    private fun trips(dump: CardDump, r: Resources): List<Trip> {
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
                    type = code?.let { c -> EVENT_TYPES[c and 0x0F]?.let { r.getString(it) } ?: r.getString(R.string.event_other, c and 0x0F) },
                    provider = e["EventServiceProvider"]?.toInt()?.let { PROVIDERS[it] ?: r.getString(R.string.provider_other, it) },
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
