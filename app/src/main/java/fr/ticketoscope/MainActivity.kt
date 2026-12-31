/*
 * Hannibal Lecteur — lecteur de cartes de transport Calypso (Navigo Easy)
 * Copyright (C) 2026 Les contributeurs d'Hannibal Lecteur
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
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import io.github.auborddulit.kit.base.R as KitR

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
        data object About : Screen
    }

    /** Écrans des réglages (ouverts par-dessus l'écran en cours, qu'on retrouve en revenant). */
    private val Screen.isSettings: Boolean get() = this == Screen.Settings || this == Screen.About

    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private var nfc: NfcAdapter? = null
    private var screen: Screen = Screen.Waiting
    private var beforeSettings: Screen = Screen.Waiting
    private var frame: FrameLayout? = null

    private val nfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshNfcState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        nfc = NfcAdapter.getDefaultAdapter(this)
        render()
    }

    /**
     * Langue ou mode clair / sombre du téléphone changés : on redessine l'écran en cours, sans perdre la lecture
     * affichée (l'activité gère elle-même ces changements, voir le manifeste).
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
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
                if (!screen.isSettings) show(Screen.NfcOff)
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
            Screen.About -> show(Screen.Settings)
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
            val summary = CardAnalyzer.analyze(CardDump(tag.id, null, null, emptyMap(), emptyList(), techs), resources)
            runOnUiThread { show(Screen.Unknown(summary)) }
            return
        }
        runOnUiThread { show(Screen.Reading(0)) }
        try {
            isoDep.connect()
            isoDep.timeout = 3000
            val dump = CalypsoReader { command -> isoDep.transceive(command) }
                .readAll(tag.id, techs) { step -> runOnUiThread { if (screen is Screen.Reading) show(Screen.Reading(step)) } }
            val summary = CardAnalyzer.analyze(dump, resources)
            val now = System.currentTimeMillis()
            if (summary.recognized) prefs.saveLastRead(dump, now)
            runOnUiThread { show(if (summary.recognized) Screen.Result(summary, now, 0) else Screen.Unknown(summary)) }
        } catch (e: TagLostException) {
            runOnUiThread {
                show(Screen.Failure(getString(R.string.fail_removed_title), getString(R.string.fail_removed_text)))
            }
        } catch (e: IOException) {
            runOnUiThread {
                show(Screen.Failure(getString(R.string.fail_read_title), getString(R.string.fail_read_text, e.message ?: e.javaClass.simpleName)))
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
        if (!next.isSettings && !screen.isSettings) beforeSettings = next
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
            Screen.About -> aboutScreen()
        }
        root.setBackgroundColor(palette.background)
        // Un cadre autour de l'écran, pour poser les bandeaux par-dessus
        frame = FrameLayout(this).apply { addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        setContentView(frame)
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

    private fun appBar(): View = ui.homeBar { show(Screen.Settings) }

    // ---------- 1. Attente ----------

    private fun waitingScreen(): View {
        val chips = ui.horizontal(8).apply {
            addView(ui.chip(getString(R.string.chip_read_only)))
            addView(ui.chip(getString(R.string.chip_offline)))
        }
        val content = messageContent(
            Illustration.Kind.WAITING,
            getString(R.string.waiting_title),
            getString(R.string.waiting_text),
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
                    addView(ui.text(getString(R.string.last_read), 15f, bold = true))
                    addView(ui.text(relative(toLocal(time)), 14f, ui.p.textSecondary))
                }))
                addView(ui.tonalPill(getString(R.string.see_again)) { show(Screen.Result(CardAnalyzer.analyze(dump, resources), time, 0)) })
                ui.matchWidth(this, 0, 16)
                (layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(24)
            }
        }
        return page(appBar(), content, bottom)
    }

    // ---------- 2. Lecture ----------

    private fun readingScreen(step: Int): View {
        val labels = listOf(R.string.step_detected, R.string.step_trips, R.string.step_tickets, R.string.step_counters).map { getString(it) }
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
            ui.homeBar { show(Screen.Settings) },
            messageContent(Illustration.Kind.READING, getString(R.string.reading_title), getString(R.string.reading_text), steps),
        )
    }

    // ---------- 3. NFC ----------

    private fun nfcOffScreen(): View {
        val button = ui.primaryButton(getString(R.string.nfc_enable), R.drawable.ic_settings) {
            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
        }
        ui.matchWidth(button)
        val hint = ui.text(
            getString(R.string.nfc_hint),
            14f, ui.p.textSecondary, center = true,
        )
        return page(
            appBar(),
            messageContent(
                Illustration.Kind.NFC_OFF, getString(R.string.nfc_off_title),
                getString(R.string.nfc_off_text), button, hint,
            ),
        )
    }

    private fun noNfcScreen(): View = page(
        appBar(),
        messageContent(
            Illustration.Kind.NFC_OFF, getString(R.string.no_nfc_title),
            getString(R.string.no_nfc_text),
        ),
    )

    // ---------- 4. Erreur de lecture ----------

    private fun failureScreen(s: Screen.Failure): View {
        val tips = ui.card(14).apply {
            listOf(
                R.drawable.ic_clock to getString(R.string.tip_hold),
                R.drawable.ic_phone to getString(R.string.tip_aim),
                R.drawable.ic_case to getString(R.string.tip_case),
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
            addView(infoRow(getString(R.string.info_tech), summary.techs.joinToString(", ").ifEmpty { "?" }, mono = false))
            addView(infoRow(getString(R.string.info_nfc_id), summary.info.nfcId?.chunked(4)?.joinToString(" ") ?: "?", mono = true))
            addView(ui.matchWidth(ui.outlinedButton(getString(R.string.see_raw), R.drawable.ic_code) {
                show(Screen.Result(summary, System.currentTimeMillis(), 1))
            }, 6))
        }
        ui.matchWidth(info)
        return page(
            appBar(),
            messageContent(
                Illustration.Kind.UNKNOWN, getString(R.string.unknown_title),
                getString(R.string.unknown_text),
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
        val text = s.summary.asText(resources)
        val top = ui.topBar(
            getString(R.string.my_card), { show(Screen.Waiting) },
            ui.iconButton(R.drawable.ic_copy, getString(R.string.copy_all), ui.p.text) { copy(text) },
            ui.iconButton(R.drawable.ic_share, getString(R.string.share), ui.p.text) { share(text) },
        )
        val content = ui.vertical().apply {
            setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24))
            addView(tabs(s))
            if (s.tab == 0) summaryTab(this, s.summary) else rawTab(this, s.summary)
            addView(ui.matchWidth(ui.primaryButton(getString(R.string.copy_all), R.drawable.ic_copy) { copy(text) }, 24))
            addView(ui.matchWidth(ui.outlinedButton(getString(R.string.share_anonymous), R.drawable.ic_share) {
                share(s.summary.anonymizedText(resources))
            }, 12))
        }
        return page(top, content)
    }

    /** Les deux parties du résultat, en sélecteur à cases sous l'en-tête (kit graphisme). */
    private fun tabs(s: Screen.Result): View =
        ui.segmented(listOf(getString(R.string.tab_summary), getString(R.string.tab_raw)), s.tab) { show(s.copy(tab = it)) }.apply {
            ui.matchWidth(this)
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(16)
        }

    private fun summaryTab(parent: LinearLayout, summary: CardSummary) {
        val info = summary.info
        parent.addView(ui.vertical(16).apply {
            background = ui.rounded(ui.p.container, 16)
            setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20))
            val subtitle = getString(if (info.isIleDeFrance) R.string.card_calypso_idf else R.string.card_calypso)
            addView(ui.vertical(4).apply {
                addView(ui.text(subtitle, 13f, ui.p.onContainer).apply { alpha = 0.85f; letterSpacing = 0.03f })
                addView(ui.text(
                    when {
                        !summary.recognized -> getString(R.string.unknown_title)
                        info.isIleDeFrance -> getString(R.string.card_navigo)
                        info.networkName != null -> info.networkName
                        else -> getString(R.string.card_transit)
                    },
                    26f, ui.p.onContainer, bold = true,
                ))
            })
            addView(ui.horizontal(12).apply {
                addView(ui.weight(heroField(getString(R.string.valid_until), info.validUntil?.format(DATE) ?: "—", mono = false)))
                addView(ui.weight(heroField(getString(R.string.chip_number), info.chipNumber ?: "—", mono = true)))
            })
        })

        if (!summary.recognized) return

        parent.addView(ui.sectionTitle(getString(R.string.step_tickets)))
        if (summary.tickets.isEmpty()) {
            parent.addView(ui.card().apply { addView(ui.text(getString(R.string.no_ticket), 15f, ui.p.textSecondary)) })
        }
        summary.tickets.forEachIndexed { i, ticket ->
            parent.addView(ticketCard(ticket).apply { if (i > 0) ui.matchWidth(this, 10) })
        }

        parent.addView(ui.sectionTitle(getString(R.string.step_trips)))
        parent.addView(ui.vertical().apply {
            background = ui.rounded(ui.p.surface, 16)
            setPadding(0, ui.dp(4), 0, ui.dp(4))
            if (summary.trips.isEmpty()) {
                addView(ui.text(getString(R.string.no_trip), 15f, ui.p.textSecondary).apply {
                    setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
                })
            }
            summary.trips.forEachIndexed { i, trip ->
                if (i > 0) addView(View(context).apply {
                    setBackgroundColor(ui.p.outline)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1)).apply {
                        leftMargin = ui.dp(16)
                        rightMargin = ui.dp(16)
                    }
                })
                addView(tripRow(trip))
            }
        })
        parent.addView(ui.text(
            getString(R.string.trips_note),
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
                    addView(ui.text(resources.getQuantityString(R.plurals.remaining_label, remaining), 11f, fg, center = true).apply { maxLines = 1 })
                })
            }
            addView(ui.weight(ui.vertical(2).apply {
                addView(ui.text(ticket.title, 16f, bold = true))
                if (remaining != null) {
                    addView(ui.text(
                        if (remaining == 0) getString(R.string.book_empty)
                        else resources.getQuantityString(R.plurals.tickets_left, remaining, remaining),
                        14f, if (remaining == 0) ui.p.textSecondary else ui.p.primary, bold = remaining > 0,
                    ))
                }
            }))
            if (!ticket.decoded) {
                addView(ui.text(getString(R.string.not_decoded), 12f, ui.p.textSecondary, bold = true).apply {
                    background = ui.rounded(ui.p.surfaceVariant, 8)
                    setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
                })
            }
        })
        ticket.details.forEach { line ->
            val isBytes = line.startsWith(getString(R.string.bytes, ""))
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
                addView(ui.weight(ui.text(trip.title(resources), 16f, bold = true)))
                addView(ui.text(relativeShort(trip.dateTime), 14f, ui.p.textSecondary))
            })
            trip.subtitle(resources).takeIf { it.isNotEmpty() }?.let { addView(ui.text(it, 14f, ui.p.textSecondary)) }
        }))
    }

    private fun rawTab(parent: LinearLayout, summary: CardSummary) {
        val files = ui.vertical(10)
        summary.selectResponse?.let { files.addView(rawCard(getString(R.string.raw_select), null, listOf(null to it))) }
        for (f in summary.rawFiles) {
            files.addView(rawCard(f.label, f.sfi, f.records.mapIndexed { i, r -> getString(R.string.raw_record, i + 1) to r }))
        }
        if (summary.rawFiles.isEmpty() && summary.selectResponse == null) {
            files.addView(ui.card().apply { addView(ui.text(getString(R.string.no_file), 15f, ui.p.textSecondary)) })
        }
        parent.addView(ui.matchWidth(files))

        parent.addView(ui.sectionTitle(getString(R.string.section_exchanges)))
        parent.addView(ui.vertical().apply {
            background = ui.rounded(ui.p.surface, 16)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            if (summary.apduLog.isEmpty()) addView(ui.text(getString(R.string.no_exchange), 13f, ui.p.textSecondary))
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
                name?.let { addView(ui.text(if (bytes.isAllZero()) getString(R.string.raw_empty, it) else it, 12f, ui.p.textSecondary)) }
                addView(ui.text(bytes.toHexLines().joinToString("\n"), 12.5f, if (bytes.isAllZero()) ui.p.textSecondary else ui.p.text, mono = true).apply {
                    setTextIsSelectable(true)
                })
            })
        }
        ui.matchWidth(this)
    }

    // ---------- 8. Réglages (maquette docs/maquettes/tic-03-reglages) ----------

    private fun settingsScreen(): View {
        val content = ui.vertical().apply {
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24))

            // Apparence : thème et couleur d'accent
            addView(ui.sectionTitle(getString(KitR.string.kit_section_apparence)))
            addView(ui.matchWidth(ui.card(8).apply {
                addView(ui.text(getString(KitR.string.kit_theme), 16f))
                addView(ui.matchWidth(ui.segmented(ThemeMode.entries.map { getString(it.label) }, ThemeMode.entries.indexOf(prefs.theme)) {
                    prefs.theme = ThemeMode.entries[it]
                    render()
                }))
                addView(ui.text(getString(R.string.theme_help), 13f, ui.p.textSecondary))
                addView(ui.text(getString(KitR.string.kit_accent), 16f).apply { setPadding(0, ui.dp(12), 0, 0) })
                val accents = Accent.entries.filter { it != Accent.SYSTEM || Prefs.dynamicColorAvailable }
                    .map { a -> a to if (a == Accent.SYSTEM) null else Palette.accentColors(this@MainActivity, a, ui.p.dark)[0] }
                addView(ui.matchWidth(ui.swatches(accents, prefs.accent) {
                    prefs.accent = it
                    render()
                }))
                addView(ui.text(
                    getString(if (Prefs.dynamicColorAvailable) KitR.string.kit_accent_aide_systeme else KitR.string.kit_accent_aide_sans_systeme),
                    13f, ui.p.textSecondary,
                ))
            }))

            // Langue (Android 13 et plus)
            if (Language.available) {
                addView(ui.sectionTitle(getString(KitR.string.kit_section_langue)))
                val values = listOf("", "fr", "en")
                val labels = listOf(getString(KitR.string.kit_langue_systeme), getString(R.string.language_fr), getString(R.string.language_en))
                addView(ui.matchWidth(ui.card().apply {
                    addView(ui.matchWidth(ui.segmented(labels, values.indexOf(Language.current(this@MainActivity)).coerceAtLeast(0)) {
                        Language.set(this@MainActivity, values[it])
                    }))
                }))
            }

            // L'appli
            addView(ui.sectionTitle(getString(KitR.string.kit_section_l_appli)))
            addView(ui.matchWidth(ui.card().apply {
                setPadding(ui.dp(16), ui.dp(4), ui.dp(8), ui.dp(4))
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_a_propos)) { show(Screen.About) }))
            }))
            addView(ui.matchWidth(ui.text(getString(R.string.footer, versionName()), 12f, ui.p.textSecondary, center = true).apply {
                setPadding(0, ui.dp(20), 0, 0)
            }))
        }
        return page(ui.topBar(getString(KitR.string.kit_reglages), { show(beforeSettings) }), content)
    }

    // ---------- 9. À propos (maquette docs/maquettes/tic-04-a-propos) ----------

    private fun aboutScreen(): View {
        val content = ui.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(24))
            addView(ui.icon(R.drawable.ic_trait, ui.p.text, 56))
            addView(TextView(context).apply {
                text = ui.wordmark()
                textSize = 30f
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = getString(R.string.app_name)
            })
            addView(ui.text(getString(R.string.signature), 14f, ui.p.textSecondary, center = true).apply {
                setTypeface(typeface, android.graphics.Typeface.ITALIC)
                setPadding(0, ui.dp(2), 0, ui.dp(20))
            })
            addView(ui.matchWidth(ui.card(0).apply {
                setPadding(ui.dp(16), ui.dp(4), ui.dp(8), ui.dp(4))
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_version), versionName())))
                addView(ui.separator())
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_quoi_de_neuf)) { open("$SOURCE_URL/releases") }))
            }))
            addView(ui.matchWidth(ui.sectionTitle(getString(KitR.string.kit_envoi_internet))))
            addView(ui.matchWidth(ui.card(4).apply {
                addView(ui.text(getString(KitR.string.kit_rien_envoye), 15f))
                addView(ui.text(getString(R.string.about_permissions), 13f, ui.p.textSecondary))
            }))
            addView(ui.matchWidth(ui.card(0).apply {
                setPadding(ui.dp(16), ui.dp(4), ui.dp(8), ui.dp(4))
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_licence), "GPL-3.0") { open(LICENCE_URL) }))
                addView(ui.separator())
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_code_source), "GitHub") { open(SOURCE_URL) }))
                addView(ui.separator())
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_auteur), "auborddulit")))
                addView(ui.separator())
                addView(ui.matchWidth(ui.row(getString(KitR.string.kit_bibliotheques), LIBRARIES.size.toString()) { showLibraries() }))
            }, 24))
            addView(ui.matchWidth(ui.text(getString(R.string.about_independent), 12f, ui.p.textSecondary, center = true).apply {
                setPadding(ui.dp(8), ui.dp(16), ui.dp(8), 0)
            }))
        }
        return page(ui.topBar(getString(KitR.string.kit_a_propos), { show(Screen.Settings) }), content)
    }

    private fun showLibraries() {
        android.app.AlertDialog.Builder(this)
            .setTitle(KitR.string.kit_bibliotheques)
            .setMessage(LIBRARIES.joinToString("\n\n") { (name, licence) -> "$name\n$licence" })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun open(address: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
        } catch (e: android.content.ActivityNotFoundException) {
            frame?.let { ui.banner(it, address) }
        }
    }

    @Suppress("DEPRECATION")
    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    // ---------- Outils ----------

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        frame?.let { ui.banner(it, getString(R.string.copied)) }
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_subject))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_title)))
    }

    private fun toLocal(millis: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

    private fun dayName(dateTime: LocalDateTime): String = when (dateTime.toLocalDate()) {
        LocalDate.now() -> getString(R.string.today)
        LocalDate.now().minusDays(1) -> getString(R.string.yesterday)
        else -> dateTime.format(DATE)
    }

    /** « Aujourd'hui à 18:42 », « Hier à 08:05 » ou « 03/12/2026 à 19:10 ». */
    private fun relative(dateTime: LocalDateTime): String =
        getString(R.string.day_at_time, dayName(dateTime), dateTime.format(HOUR))

    /** « Aujourd'hui · 18:42 », pour la liste des trajets. */
    private fun relativeShort(dateTime: LocalDateTime): String = dayName(dateTime) + " · " + dateTime.format(HOUR)

    companion object {
        private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        private val HOUR = DateTimeFormatter.ofPattern("HH:mm")
        private const val SOURCE_URL = "https://github.com/auborddulit/ticketoscope"
        private const val LICENCE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

        /** Ce que l'app contient d'autres projets, avec leur licence. */
        private val LIBRARIES = listOf(
            "Kit graphisme (auborddulit)" to "MIT",
            "Outfit" to "SIL Open Font License 1.1",
        )
    }
}
