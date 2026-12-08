/*
 * Ticketoscope — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs de Ticketoscope
 * Licence : GNU GPL v3 ou ultérieure. Voir le fichier LICENSE.
 */
package fr.ticketoscope

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : Activity(), NfcAdapter.ReaderCallback {

    /** Les écrans de l'app. */
    private sealed interface Screen {
        data object Waiting : Screen
        data class Reading(val step: Int) : Screen
        data object NfcOff : Screen
        data object NoNfc : Screen
        data class Failure(val title: String, val message: String) : Screen
        data class Unknown(val summary: CardSummary) : Screen
        data class Result(val summary: CardSummary, val readAt: Long, val tab: Int) : Screen
        data object Settings : Screen
    }

    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private var nfc: NfcAdapter? = null
    private var screen: Screen = Screen.Waiting
    private var beforeSettings: Screen = Screen.Waiting

    private val nfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshNfcState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        nfc = NfcAdapter.getDefaultAdapter(this)
        render()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(nfcStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(nfcStateReceiver, filter)
        }
        refreshNfcState()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(nfcStateReceiver)
        nfc?.disableReaderMode(this)
    }

    /** Affiche l'écran NFC si besoin, et active la lecture des cartes. */
    private fun refreshNfcState() {
        val adapter = nfc
        when {
            adapter == null -> show(Screen.NoNfc)
            !adapter.isEnabled -> {
                adapter.disableReaderMode(this)
                if (screen != Screen.Settings) show(Screen.NfcOff)
            }
            else -> {
                if (screen == Screen.NfcOff || screen == Screen.NoNfc) show(Screen.Waiting)
                // Le « mode lecteur » donne la carte directement à l'app tant qu'elle est à l'écran.
                adapter.enableReaderMode(
                    this,
                    this,
                    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
                        NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                    Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 1000) },
                )
            }
        }
    }

    @Deprecated("Gestion simple du bouton retour")
    override fun onBackPressed() {
        when (screen) {
            Screen.Settings -> show(beforeSettings)
            is Screen.Result, is Screen.Unknown, is Screen.Failure -> show(Screen.Waiting)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // ---------- Lecture de la carte ----------

    /** Appelé (hors du fil de l'interface) quand une carte est posée sur le téléphone. */
    override fun onTagDiscovered(tag: Tag) {
        val techs = tag.techList.map { it.substringAfterLast('.') }
        val isoDep = IsoDep.get(tag)
        if (isoDep == null) {
            val summary = CardAnalyzer.analyze(CardDump(tag.id, null, null, emptyMap(), emptyList(), techs))
            runOnUiThread { show(Screen.Unknown(summary)) }
            return
        }
        runOnUiThread { show(Screen.Reading(0)) }
        try {
            isoDep.connect()
            isoDep.timeout = 3000
            val dump = CalypsoReader { command -> isoDep.transceive(command) }
                .readAll(tag.id, techs) { step -> runOnUiThread { if (screen is Screen.Reading) show(Screen.Reading(step)) } }
            val summary = CardAnalyzer.analyze(dump)
            val now = System.currentTimeMillis()
            if (summary.recognized) prefs.saveLastRead(dump, now)
            runOnUiThread { show(if (summary.recognized) Screen.Result(summary, now, 0) else Screen.Unknown(summary)) }
        } catch (e: TagLostException) {
            runOnUiThread {
                show(Screen.Failure("Carte retirée trop tôt", "Repose-la : Ticketoscope attend déjà la prochaine lecture."))
            }
        } catch (e: IOException) {
            runOnUiThread {
                show(Screen.Failure("Lecture impossible", "La carte n'a pas répondu (${e.message ?: e.javaClass.simpleName}). Repose-la pour réessayer."))
            }
        } finally {
            try {
                isoDep.close()
            } catch (e: IOException) {
                // déjà fermée, rien à faire
            }
        }
    }

    // ---------- Affichage ----------

    private fun show(next: Screen) {
        if (next != Screen.Settings && screen != Screen.Settings) beforeSettings = next
        screen = next
        render()
    }

    private fun render() {
        val palette = Palette.resolve(this, prefs)
        ui = Ui(this, palette)
        applySystemBars(palette)
        val root = when (val s = screen) {
            Screen.Waiting -> waitingScreen()
            is Screen.Reading -> readingScreen(s.step)
            Screen.NfcOff -> nfcOffScreen()
            Screen.NoNfc -> noNfcScreen()
            is Screen.Failure -> failureScreen(s)
            is Screen.Unknown -> unknownScreen(s.summary)
            is Screen.Result -> resultScreen(s)
            Screen.Settings -> settingsScreen()
        }
        root.setBackgroundColor(palette.background)
        setContentView(root)
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(p: Palette) {
        window.statusBarColor = p.background
        window.navigationBarColor = p.background
        window.decorView.setBackgroundColor(p.background)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (p.dark) 0 else mask, mask)
        } else {
            val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (p.dark) flags and light.inv() else flags or light
        }
    }

    /** Un écran avec une barre en haut, un contenu qui défile, et éventuellement un bas fixe. */
    private fun page(top: View, content: View, bottom: View? = null): LinearLayout = ui.vertical().apply {
        addView(top)
        addView(ScrollView(this@MainActivity).apply {
            isFillViewport = true
            addView(content)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })
        if (bottom != null) addView(bottom)
    }

    /** Le modèle des écrans « message » : illustration, titre, texte, puis des éléments en plus. */
    private fun messageContent(kind: Illustration.Kind, title: String, message: String, vararg extras: View): LinearLayout =
        ui.vertical(24).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(28), ui.dp(24), ui.dp(28), ui.dp(24))
            addView(Illustration(this@MainActivity, kind, ui.p).apply {
                layoutParams = LinearLayout.LayoutParams(ui.dp(220), ui.dp(220))
            })
            addView(ui.matchWidth(ui.vertical(12).apply {
                addView(ui.matchWidth(ui.title(title)))
                addView(ui.matchWidth(ui.text(message, 16f, ui.p.textSecondary, center = true)))
            }))
            extras.forEach { addView(it) }
        }

    private fun appBar(): View = ui.topBar(
        "Ticketoscope", null,
        ui.iconButton(R.drawable.ic_settings, "Réglages") { show(Screen.Settings) },
    )

    // ---------- 1. Attente ----------

    private fun waitingScreen(): View {
        val chips = ui.horizontal(8).apply {
            addView(ui.chip("Lecture seule"))
            addView(ui.chip("Sans Internet"))
        }
        val content = messageContent(
            Illustration.Kind.WAITING,
            "Pose ta carte au dos du téléphone",
            "Navigo Easy ou autre carte Calypso. Garde-la immobile 1 à 2 secondes, près de l'appareil photo.",
            chips,
        )
        val last = prefs.lastRead()
        val bottom = last?.let { (dump, time) ->
            ui.card().apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                with(ui) { gap(14) }
                addView(FrameLayout(context).apply {
                    background = ui.rounded(ui.p.container, 12)
                    layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
                    addView(ui.icon(R.drawable.ic_history, ui.p.onContainer, 22).apply {
                        layoutParams = FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER)
                    })
                })
                addView(ui.weight(ui.vertical().apply {
                    addView(ui.text("Dernière lecture", 15f, bold = true))
                    addView(ui.text(relative(toLocal(time), " à "), 14f, ui.p.textSecondary))
                }))
                addView(ui.tonalPill("Revoir") { show(Screen.Result(CardAnalyzer.analyze(dump), time, 0)) })
                ui.matchWidth(this, 0, 16)
                (layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(24)
            }
        }
        return page(appBar(), content, bottom)
    }

    // ---------- 2. Lecture ----------

    private fun readingScreen(step: Int): View {
        val labels = listOf("Carte de transport détectée", "Derniers trajets", "Titres chargés", "Compteurs")
        val steps = ui.card(14).apply {
            labels.forEachIndexed { index, label ->
                val done = step > index
                val current = step == index
                addView(ui.horizontal(12).apply {
                    addView(
                        when {
                            done -> ui.icon(R.drawable.ic_check_circle, ui.p.primary, 22)
                            current -> ProgressBar(context).apply {
                                isIndeterminate = true
                                indeterminateTintList = ColorStateList.valueOf(ui.p.primary)
                                layoutParams = LinearLayout.LayoutParams(ui.dp(22), ui.dp(22))
                            }
                            else -> ui.icon(R.drawable.ic_circle_empty, ui.p.textSecondary, 22)
                        },
                    )
                    addView(ui.text(label, 15f, if (done || current) ui.p.text else ui.p.textSecondary, bold = current))
                })
            }
        }
        ui.matchWidth(steps)
        return page(
            ui.topBar("Ticketoscope", null),
            messageContent(Illustration.Kind.READING, "Lecture en cours…", "Ne bouge pas la carte.", steps),
        )
    }

    // ---------- 3. NFC ----------

    private fun nfcOffScreen(): View {
        val button = ui.primaryButton("Activer le NFC", R.drawable.ic_settings) {
            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
        }
        ui.matchWidth(button)
        val hint = ui.text(
            "Ou : Paramètres › Appareils connectés › Préférences de connexion › NFC",
            14f, ui.p.textSecondary, center = true,
        )
        return page(
            appBar(),
            messageContent(
                Illustration.Kind.NFC_OFF, "Le NFC est désactivé",
                "Ticketoscope a besoin du NFC pour lire ta carte. Active-le, puis reviens ici.", button, hint,
            ),
        )
    }

    private fun noNfcScreen(): View = page(
        appBar(),
        messageContent(
            Illustration.Kind.NFC_OFF, "Pas de NFC",
            "Ce téléphone n'a pas de puce NFC : Ticketoscope ne peut pas lire de carte avec.",
        ),
    )

    // ---------- 4. Erreur de lecture ----------

    private fun failureScreen(s: Screen.Failure): View {
        val tips = ui.card(14).apply {
            listOf(
                R.drawable.ic_clock to "Laisse la carte posée 2 secondes, sans la faire glisser.",
                R.drawable.ic_phone to "Vise le haut du dos du téléphone, près de l'appareil photo.",
                R.drawable.ic_case to "Une coque épaisse peut gêner : essaie sans.",
            ).forEach { (icon, label) ->
                addView(ui.horizontal(12).apply {
                    gravity = Gravity.TOP
                    addView(ui.icon(icon, ui.p.primary, 22))
                    addView(ui.weight(ui.text(label, 15f)))
                })
            }
        }
        ui.matchWidth(tips)
        return page(appBar(), messageContent(Illustration.Kind.TAG_LOST, s.title, s.message, tips))
    }

    // ---------- 5. Carte inconnue ----------

    private fun unknownScreen(summary: CardSummary): View {
        val info = ui.card(10).apply {
            addView(infoRow("Technologie", summary.techs.joinToString(", ").ifEmpty { "?" }, mono = false))
            addView(infoRow("Identifiant NFC", summary.info.nfcId?.chunked(4)?.joinToString(" ") ?: "?", mono = true))
            addView(ui.matchWidth(ui.outlinedButton("Voir les données brutes", R.drawable.ic_code) {
                show(Screen.Result(summary, System.currentTimeMillis(), 1))
            }, 6))
        }
        ui.matchWidth(info)
        return page(
            appBar(),
            messageContent(
                Illustration.Kind.UNKNOWN, "Carte non reconnue",
                "Ce n'est pas une carte de transport Calypso. Carte bancaire, badge d'immeuble ou carte d'un autre réseau ?",
                info,
            ),
        )
    }

    private fun infoRow(label: String, value: String, mono: Boolean): View = ui.horizontal(12).apply {
        addView(ui.weight(ui.text(label, 14f, ui.p.textSecondary)))
        addView(ui.text(value, 14f, bold = !mono, mono = mono))
    }

    // ---------- 6 et 7. Résultat ----------

    private fun resultScreen(s: Screen.Result): View {
        val text = s.summary.asText()
        val top = ui.topBar(
            "Ma carte", { show(Screen.Waiting) },
            ui.iconButton(R.drawable.ic_copy, "Copier toutes les données") { copy(text) },
            ui.iconButton(R.drawable.ic_share, "Partager") { share(text) },
        )
        val content = ui.vertical().apply {
            setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24))
            addView(tabs(s))
            if (s.tab == 0) summaryTab(this, s.summary) else rawTab(this, s.summary)
            addView(ui.matchWidth(ui.primaryButton("Copier toutes les données", R.drawable.ic_copy) { copy(text) }, 24))
        }
        return page(top, content)
    }

    private fun tabs(s: Screen.Result): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = ui.rounded(0, 22, ui.p.outline)
        clipToOutline = true
        listOf("Résumé", "Données brutes").forEachIndexed { index, label ->
            val selected = index == s.tab
            addView(ui.horizontal(6).apply {
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(42)
                background = ui.ripple(if (selected) ui.rounded(ui.p.container, 22) else null, 22)
                if (selected) addView(ui.icon(R.drawable.ic_check, ui.p.onContainer, 16))
                addView(ui.text(label, 14f, if (selected) ui.p.onContainer else ui.p.textSecondary, bold = true))
                isClickable = true
                contentDescription = label
                setOnClickListener { if (!selected) show(s.copy(tab = index)) }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        ui.matchWidth(this)
        (layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(16)
    }

    private fun summaryTab(parent: LinearLayout, summary: CardSummary) {
        val info = summary.info
        parent.addView(ui.vertical(16).apply {
            background = ui.rounded(ui.p.container, 24)
            setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20))
            val subtitle = if (info.isIleDeFrance) "CARTE CALYPSO · ÎLE-DE-FRANCE" else "CARTE CALYPSO"
            addView(ui.vertical(4).apply {
                addView(ui.text(subtitle, 13f, ui.p.onContainer).apply { alpha = 0.85f; letterSpacing = 0.03f })
                addView(ui.text(
                    if (!summary.recognized) "Carte non reconnue" else if (info.isIleDeFrance) "Carte Navigo" else "Carte de transport",
                    26f, ui.p.onContainer, bold = true,
                ))
            })
            addView(ui.horizontal(12).apply {
                addView(ui.weight(heroField("Valable jusqu'au", info.validUntil?.format(DATE) ?: "—", mono = false)))
                addView(ui.weight(heroField("N° de puce", info.chipNumber ?: "—", mono = true)))
            })
        })

        if (!summary.recognized) return

        parent.addView(ui.sectionTitle("Titres chargés"))
        if (summary.tickets.isEmpty()) {
            parent.addView(ui.card().apply { addView(ui.text("Aucun titre trouvé sur la carte.", 15f, ui.p.textSecondary)) })
        }
        summary.tickets.forEachIndexed { i, ticket ->
            parent.addView(ticketCard(ticket).apply { if (i > 0) ui.matchWidth(this, 10) })
        }

        parent.addView(ui.sectionTitle("Derniers trajets"))
        parent.addView(ui.vertical().apply {
            background = ui.rounded(ui.p.surface, 20)
            setPadding(0, ui.dp(4), 0, ui.dp(4))
            if (summary.trips.isEmpty()) {
                addView(ui.text("Aucune validation enregistrée.", 15f, ui.p.textSecondary).apply {
                    setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
                })
            }
            summary.trips.forEachIndexed { i, trip ->
                if (i > 0) addView(View(context).apply {
                    setBackgroundColor(ui.p.surfaceVariant)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1))
                })
                addView(tripRow(trip))
            }
        })
        parent.addView(ui.text(
            "La carte garde ses dernières validations. Les noms des stations ne sont pas encore affichés.",
            13f, ui.p.textSecondary,
        ).apply { setPadding(ui.dp(8), ui.dp(12), ui.dp(8), 0) })
    }

    private fun heroField(label: String, value: String, mono: Boolean): View = ui.vertical(2).apply {
        addView(ui.text(label, 12f, ui.p.onContainer).apply { alpha = 0.85f })
        addView(ui.text(value, 16f, ui.p.onContainer, bold = !mono, mono = mono))
    }

    private fun ticketCard(ticket: Ticket): LinearLayout = ui.card(10).apply {
        addView(ui.horizontal(16).apply {
            val remaining = ticket.remaining
            if (remaining != null) {
                val empty = remaining == 0
                val fg = if (empty) ui.p.textSecondary else ui.p.onPrimary
                addView(ui.vertical().apply {
                    gravity = Gravity.CENTER
                    background = ui.rounded(if (empty) ui.p.surfaceVariant else ui.p.primary, 16)
                    layoutParams = LinearLayout.LayoutParams(ui.dp(72), ui.dp(64))
                    addView(ui.text(remaining.toString(), 24f, fg, bold = true, center = true).apply { maxLines = 1 })
                    addView(ui.text(if (remaining > 1) "restants" else "restant", 11f, fg, center = true).apply { maxLines = 1 })
                })
            }
            addView(ui.weight(ui.vertical(2).apply {
                addView(ui.text(ticket.title, 16f, bold = true))
                if (remaining != null) {
                    addView(ui.text(
                        when (remaining) {
                            0 -> "Carnet vide"
                            1 -> "1 ticket restant"
                            else -> "$remaining tickets restants"
                        },
                        14f, if (remaining == 0) ui.p.textSecondary else ui.p.primary, bold = remaining > 0,
                    ))
                }
            }))
            if (!ticket.decoded) {
                addView(ui.text("Non décodé", 12f, ui.p.textSecondary, bold = true).apply {
                    background = ui.rounded(ui.p.surfaceVariant, 8)
                    setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
                })
            }
        })
        ticket.details.forEach { line ->
            val isBytes = line.startsWith("Octets : ")
            addView(ui.text(line, if (isBytes) 12.5f else 14f, ui.p.textSecondary, mono = isBytes))
        }
        ui.matchWidth(this)
    }

    private fun tripRow(trip: Trip): View = ui.horizontal(14).apply {
        gravity = Gravity.TOP
        setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        val icon = when (trip.mode) {
            Mode.METRO -> R.drawable.ic_metro
            Mode.BUS, Mode.INTERCITY_BUS -> R.drawable.ic_bus
            Mode.TRAM -> R.drawable.ic_tram
            Mode.TRAIN -> R.drawable.ic_train
            Mode.PARKING, Mode.OTHER -> R.drawable.ic_ticket
        }
        addView(ui.iconBadge(icon, ui.p.container, ui.p.onContainer))
        addView(ui.weight(ui.vertical(2).apply {
            addView(ui.horizontal(8).apply {
                addView(ui.weight(ui.text(trip.title, 16f, bold = true)))
                addView(ui.text(relative(trip.dateTime, " · "), 14f, ui.p.textSecondary))
            })
            if (trip.subtitle.isNotEmpty()) addView(ui.text(trip.subtitle, 14f, ui.p.textSecondary))
        }))
    }

    private fun rawTab(parent: LinearLayout, summary: CardSummary) {
        val files = ui.vertical(10)
        summary.selectResponse?.let { files.addView(rawCard("Réponse de la carte (SELECT)", null, listOf(null to it))) }
        for (f in summary.rawFiles) {
            files.addView(rawCard(f.label, f.sfi, f.records.mapIndexed { i, r -> "Enregistrement ${i + 1}" to r }))
        }
        if (summary.rawFiles.isEmpty() && summary.selectResponse == null) {
            files.addView(ui.card().apply { addView(ui.text("Aucun fichier lu sur cette carte.", 15f, ui.p.textSecondary)) })
        }
        parent.addView(ui.matchWidth(files))

        parent.addView(ui.sectionTitle("Échanges avec la carte"))
        parent.addView(ui.vertical().apply {
            background = ui.rounded(ui.p.surfaceVariant, 20)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            if (summary.apduLog.isEmpty()) addView(ui.text("Aucun échange.", 13f, ui.p.textSecondary))
            for (line in summary.apduLog) {
                val sent = line.startsWith(">")
                addView(ui.text(line, 12f, if (sent) ui.p.primary else ui.p.textSecondary, mono = true).apply {
                    setTextIsSelectable(true)
                })
            }
        })
    }

    private fun rawCard(label: String, sfi: Int?, records: List<Pair<String?, ByteArray>>): View = ui.card(10).apply {
        addView(ui.horizontal(8).apply {
            addView(ui.weight(ui.text(label, 16f, bold = true)))
            if (sfi != null) addView(ui.text("SFI %02X".format(sfi), 12f, ui.p.textSecondary, mono = true))
        })
        for ((name, bytes) in records) {
            addView(ui.vertical(2).apply {
                background = ui.rounded(ui.p.hexBackground, 10)
                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
                name?.let { addView(ui.text(if (bytes.isAllZero()) "$it · vide" else it, 12f, ui.p.textSecondary)) }
                addView(ui.text(bytes.toHexLines().joinToString("\n"), 12.5f, if (bytes.isAllZero()) ui.p.textSecondary else ui.p.text, mono = true).apply {
                    setTextIsSelectable(true)
                })
            })
        }
        ui.matchWidth(this)
    }

    // ---------- 8. Réglages ----------

    private fun settingsScreen(): View {
        val p = ui.p
        val content = ui.vertical().apply {
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(24))

            addView(settingsHeader("Thème"))
            listOf(
                ThemeMode.LIGHT to R.drawable.ic_sun,
                ThemeMode.DARK to R.drawable.ic_moon,
                ThemeMode.SYSTEM to R.drawable.ic_phone,
            ).forEach { (mode, icon) ->
                val selected = prefs.theme == mode
                addView(ui.horizontal(14).apply {
                    minimumHeight = ui.dp(52)
                    background = ui.ripple(null, 12)
                    addView(ui.icon(if (selected) R.drawable.ic_radio_on else R.drawable.ic_radio_off, if (selected) p.primary else p.textSecondary))
                    addView(ui.icon(icon, p.textSecondary, 22))
                    addView(ui.text(mode.label, 16f))
                    isClickable = true
                    contentDescription = "Thème ${mode.label}" + if (selected) ", choisi" else ""
                    setOnClickListener { prefs.theme = mode; render() }
                })
            }

            addView(divider())
            addView(settingsHeader("Couleur d'accent"))
            val accents = Accent.entries.filter { it != Accent.PHONE || Prefs.dynamicColorAvailable }
            accents.chunked(3).forEach { row ->
                addView(ui.horizontal().apply {
                    setPadding(0, ui.dp(8), 0, ui.dp(8))
                    row.forEach { accent -> addView(ui.weight(swatch(accent))) }
                    repeat(3 - row.size) { addView(ui.weight(View(context))) }
                })
            }
            if (Prefs.dynamicColorAvailable) {
                addView(ui.text(
                    "« Téléphone » reprend la couleur choisie dans les réglages d'Android (Material You).",
                    13f, p.textSecondary,
                ).apply { setPadding(0, ui.dp(8), 0, 0) })
            }

            addView(divider())
            addView(settingsHeader("À propos"))
            addView(aboutRow("Version", versionName()))
            addView(aboutRow("Licence", "GPL-3.0"))
            addView(ui.horizontal(12).apply {
                minimumHeight = ui.dp(48)
                background = ui.ripple(null, 12)
                addView(ui.weight(ui.text("Code source", 16f)))
                addView(ui.icon(R.drawable.ic_external, p.textSecondary, 20))
                isClickable = true
                contentDescription = "Ouvrir le code source"
                setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL))) }
            })
        }
        return page(ui.topBar("Réglages", { show(beforeSettings) }), content)
    }

    private fun settingsHeader(label: String): TextView = ui.text(label, 14f, ui.p.primary, bold = true).apply {
        setPadding(0, ui.dp(16), 0, ui.dp(6))
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(ui.p.surfaceVariant)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1)).apply {
            topMargin = ui.dp(14)
        }
    }

    private fun aboutRow(label: String, value: String): View = ui.horizontal(12).apply {
        minimumHeight = ui.dp(44)
        addView(ui.weight(ui.text(label, 16f)))
        addView(ui.text(value, 15f, ui.p.textSecondary))
    }

    private fun swatch(accent: Accent): View = ui.vertical(8).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val selected = prefs.accent == accent
        val color = Palette.accentColors(context, accent, ui.p.dark)[0]
        val onColor = Palette.accentColors(context, accent, ui.p.dark)[1]
        addView(FrameLayout(context).apply {
            background = if (selected) ui.oval(0, ui.p.text, 2) else null
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            addView(FrameLayout(context).apply {
                background = ui.oval(color)
                if (selected) addView(ui.icon(R.drawable.ic_check, onColor, 20).apply {
                    layoutParams = FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER)
                })
                layoutParams = FrameLayout.LayoutParams(ui.dp(40), ui.dp(40))
            })
        })
        addView(ui.text(accent.label, 13f, center = true))
        background = ui.ripple(null, 16)
        setPadding(0, ui.dp(6), 0, ui.dp(6))
        isClickable = true
        contentDescription = "Couleur ${accent.label}" + if (selected) ", choisie" else ""
        setOnClickListener { prefs.accent = accent; render() }
    }

    @Suppress("DEPRECATION")
    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    // ---------- Outils ----------

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Ticketoscope", text))
        Toast.makeText(this, "Copié dans le presse-papiers", Toast.LENGTH_SHORT).show()
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Lecture Ticketoscope")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Partager la lecture"))
    }

    private fun toLocal(millis: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

    /** « Aujourd'hui à 18:42 », « Hier à 08:05 » ou « 03/12/2026 à 19:10 ». */
    private fun relative(dateTime: LocalDateTime, separator: String): String {
        val day = when (dateTime.toLocalDate()) {
            LocalDate.now() -> "Aujourd'hui"
            LocalDate.now().minusDays(1) -> "Hier"
            else -> dateTime.format(DATE)
        }
        return day + separator + dateTime.format(HOUR)
    }

    companion object {
        private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        private val HOUR = DateTimeFormatter.ofPattern("HH:mm")
        private const val SOURCE_URL = "https://github.com/auborddulit/ticketoscope"
    }
}
