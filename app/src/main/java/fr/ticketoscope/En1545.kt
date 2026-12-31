/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
 *
 * Ce programme est un logiciel libre : vous pouvez le redistribuer et/ou le
 * modifier selon les termes de la GNU General Public License version 3,
 * ou (à votre choix) toute version ultérieure, telle que publiée par la
 * Free Software Foundation. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import java.time.LocalDate
import java.time.LocalTime

/**
 * Les cartes Calypso stockent leurs données au format EN 1545 / Intercode :
 * une suite de champs de taille variable, mesurée en BITS (pas en octets).
 * Certains champs sont des « bitmaps » : chaque bit à 1 indique que le
 * champ correspondant est présent juste après.
 */

/** Lit des bits dans un tableau d'octets, bit de poids fort en premier. */
class BitReader(private val data: ByteArray) {
    val sizeInBits: Int get() = data.size * 8

    fun bits(offset: Int, length: Int): Long {
        require(length in 0..63) { "Champ trop long : $length bits" }
        if (offset + length > sizeInBits) {
            throw IndexOutOfBoundsException("Lecture hors limites : $offset+$length > $sizeInBits")
        }
        var value = 0L
        for (i in 0 until length) {
            val pos = offset + i
            val bit = (data[pos / 8].toInt() shr (7 - pos % 8)) and 1
            value = (value shl 1) or bit.toLong()
        }
        return value
    }
}

/** Description d'une structure EN 1545. */
sealed interface En1545

/** Entier de [bits] bits. Au-delà de 63 bits, le champ est simplement sauté. */
data class Num(val name: String, val bits: Int) : En1545

/** Bitmap : un masque de N bits suivi des N champs, présents si leur bit vaut 1 (bit 0 = 1er champ). */
data class Bitmap(val name: String, val fields: List<En1545>) : En1545 {
    constructor(name: String, vararg fields: En1545) : this(name, fields.toList())
}

/** Suite de champs toujours présents. */
data class Seq(val fields: List<En1545>) : En1545 {
    constructor(vararg fields: En1545) : this(fields.toList())
}

/** Compteur de [countBits] bits suivi d'autant de répétitions de [item]. */
data class Repeat(val name: String, val countBits: Int, val item: En1545) : En1545

/** Résultat du décodage : nom du champ -> valeur. */
class Parsed(val values: Map<String, Long>, val error: String?) {
    operator fun get(key: String): Long? = values[key]
    fun has(key: String) = values.containsKey(key)
}

object En1545Parser {

    /**
     * Position (en bits) de chaque champ trouvé dans [data], par nom.
     * Sert à effacer certains champs pour l'export anonymisé. Si les données sont tronquées,
     * on renvoie les champs lus jusque-là.
     */
    fun ranges(def: En1545, data: ByteArray): Map<String, IntRange> {
        val out = LinkedHashMap<String, IntRange>()
        try {
            parseInto(def, BitReader(data), 0, LinkedHashMap(), "", out)
        } catch (_: IndexOutOfBoundsException) {
        }
        return out
    }

    fun parse(def: En1545, data: ByteArray): Parsed {
        val out = LinkedHashMap<String, Long>()
        val error = try {
            parseInto(def, BitReader(data), 0, out, "", null)
            null
        } catch (e: IndexOutOfBoundsException) {
            e.message ?: "données tronquées"
        }
        return Parsed(out, error)
    }

    private fun parseInto(
        def: En1545,
        r: BitReader,
        offset: Int,
        out: MutableMap<String, Long>,
        prefix: String,
        ranges: MutableMap<String, IntRange>?,
    ): Int = when (def) {
        is Num -> {
            if (def.bits in 1..63) out[prefix + def.name] = r.bits(offset, def.bits)
            else if (offset + def.bits > r.sizeInBits) throw IndexOutOfBoundsException("Champ ${def.name} tronqué")
            if (def.bits > 0) ranges?.put(prefix + def.name, offset until offset + def.bits)
            offset + def.bits
        }
        is Seq -> def.fields.fold(offset) { off, f -> parseInto(f, r, off, out, prefix, ranges) }
        is Bitmap -> {
            val n = def.fields.size
            val mask = r.bits(offset, n)
            var off = offset + n
            def.fields.forEachIndexed { i, f ->
                if ((mask shr i) and 1L == 1L) off = parseInto(f, r, off, out, prefix, ranges)
            }
            off
        }
        is Repeat -> {
            val count = r.bits(offset, def.countBits).toInt()
            out[prefix + def.name + ".count"] = count.toLong()
            var off = offset + def.countBits
            for (i in 0 until count) off = parseInto(def.item, r, off, out, "$prefix${def.name}[$i].", ranges)
            off
        }
    }

    /** Les dates EN 1545 sont un nombre de jours depuis le 1er janvier 1997. */
    fun date(days: Long): LocalDate = LocalDate.of(1997, 1, 1).plusDays(days)

    /** Les heures EN 1545 sont un nombre de minutes depuis minuit. */
    fun time(minutes: Long): LocalTime = LocalTime.of(((minutes / 60) % 24).toInt(), (minutes % 60).toInt())
}

/** Structures Intercode utilisées par les cartes d'Île-de-France. */
object Intercode {

    val ENVIRONMENT: En1545 = Seq(
        Num("EnvVersionNumber", 6),
        Bitmap(
            "EnvBitmap",
            Num("EnvNetworkId", 24),
            Num("EnvApplicationIssuerId", 8),
            Num("EnvApplicationValidityEndDate", 14),
            Num("EnvPayMethod", 11),
            Num("EnvAuthenticator", 16),
            Num("EnvSelectList", 32),
            Bitmap("EnvData", Num("EnvCardStatus", 1), Num("EnvExtra", 0)),
        ),
    )

    val EVENT: En1545 = Seq(
        Num("EventDate", 14),
        Num("EventTime", 11),
        Bitmap(
            "EventBitmap",
            Num("EventDisplayData", 8),
            Num("EventNetworkId", 24),
            Num("EventCode", 8),
            Num("EventResult", 8),
            Num("EventServiceProvider", 8),
            Num("EventNotOkCounter", 8),
            Num("EventSerialNumber", 24),
            Num("EventDestination", 16),
            Num("EventLocationId", 16),
            Num("EventLocationGate", 8),
            Num("EventDevice", 16),
            Num("EventRouteNumber", 16),
            Num("EventRouteVariant", 8),
            Num("EventJourneyRun", 16),
            Num("EventVehicleId", 16),
            Num("EventVehicleClass", 8),
            Num("EventLocationType", 5),
            Num("EventEmployee", 240),
            Num("EventLocationReference", 16),
            Num("EventJourneyInterchanges", 8),
            Num("EventPeriodJourneys", 16),
            Num("EventTotalJourneys", 16),
            Num("EventJourneyDistance", 16),
            Num("EventPriceAmount", 16),
            Num("EventPriceUnit", 16),
            Num("EventContractPointer", 5),
            Num("EventAuthenticator", 16),
            Bitmap(
                "EventData",
                Num("EventFirstDate", 14),
                Num("EventFirstTime", 11),
                Num("EventDataSimulation", 1),
                Num("EventDataTrip", 2),
                Num("EventDataRouteDirection", 2),
            ),
        ),
    )

    val CONTRACT_LIST: En1545 = Repeat(
        "Contracts", 4,
        Bitmap(
            "ContractsBitmap",
            Num("NetworkId", 24),
            Num("Tariff", 16),
            Num("Pointer", 5),
        ),
    )

    /** Structure de contrat « FF » (la plus générique d'Intercode). */
    val CONTRACT_FF: En1545 = Bitmap(
        "ContractBitmap",
        Num("ContractNetworkId", 24),
        Num("ContractProvider", 8),
        Num("ContractTariff", 16),
        Num("ContractSerialNumber", 32),
        Bitmap("ContractCustomerInfo", Num("ContractCustomerProfile", 6), Num("ContractCustomerNumber", 32)),
        Bitmap("ContractPassengerInfo", Num("ContractPassengerClass", 8), Num("ContractPassengerTotal", 8)),
        Num("ContractVehicleClassAllowed", 6),
        Num("ContractPaymentPointer", 32),
        Num("ContractPayMethod", 11),
        Num("ContractServices", 16),
        Num("ContractPriceAmount", 16),
        Num("ContractPriceUnit", 16),
        Bitmap(
            "ContractRestriction",
            Num("ContractRestrictStart", 11),
            Num("ContractRestrictEnd", 11),
            Num("ContractRestrictDay", 8),
            Num("ContractRestrictTimeCode", 8),
            Num("ContractRestrictCode", 8),
            Num("ContractRestrictProduct", 16),
            Num("ContractRestrictLocation", 16),
        ),
        Bitmap(
            "ContractValidityInfo",
            Num("ContractStartDate", 14),
            Num("ContractStartTime", 11),
            Num("ContractEndDate", 14),
            Num("ContractEndTime", 11),
            Num("ContractDuration", 8),
            Num("ContractLimitDate", 14),
            Num("ContractZones", 8),
            Num("ContractJourneys", 16),
            Num("ContractPeriodJourneys", 16),
        ),
        Bitmap(
            "ContractJourneyData",
            Num("ContractOrigin", 16),
            Num("ContractDestination", 16),
            Num("ContractRouteNumbers", 16),
            Num("ContractRouteVariants", 8),
            Num("ContractRun", 16),
            Num("ContractVia", 16),
            Num("ContractDistance", 16),
            Num("ContractInterchange", 8),
        ),
        Bitmap(
            "ContractSaleData",
            Num("ContractSaleDate", 14),
            Num("ContractSaleTime", 11),
            Num("ContractSaleAgent", 8),
            Num("ContractSaleDevice", 16),
        ),
        Num("ContractStatus", 8),
        Num("ContractLoyaltyPoints", 16),
        Num("ContractAuthenticator", 16),
        Num("ContractData", 0),
    )
}
