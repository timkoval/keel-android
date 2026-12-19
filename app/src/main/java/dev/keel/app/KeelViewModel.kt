package dev.keel.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.keel.core.BoardFilter
import dev.keel.core.CardEligibility
import dev.keel.core.VisibleRow
import dev.keel.core.cardEligibility
import dev.keel.core.visibleRows
import dev.keel.wire.BoardSnap
import dev.keel.wire.CalendarDraft
import dev.keel.wire.CalendarEntry
import dev.keel.wire.CardSnap
import dev.keel.wire.KeelWireClient
import dev.keel.wire.PairingConfig
import dev.keel.wire.PlanSnap
import dev.keel.wire.Request
import dev.keel.wire.Response
import dev.keel.wire.ReviewSnap
import dev.keel.wire.WireCallError
import dev.keel.wire.TargetKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

enum class Screen { Pairing, Scan, Board, Card, Calendar, Settings }
enum class ConnState { Idle, Connecting, Live, Reconnecting, VersionMismatch, Unauthorized }

data class AskDraft(
    val partPicks: List<MutableList<String>> = emptyList(),
    val others: List<String> = emptyList(),
    val notes: String = "",
)

data class ConfirmAction(
    val title: String,
    val body: String,
    val confirmLabel: String,
    val requireText: String? = null,
    val request: Request,
)

data class UiState(
    val screen: Screen = Screen.Pairing,
    val paired: Boolean = false,
    val hostName: String = "",
    val wireUrl: String = "",
    val otaUrl: String = "",
    val token: String = "",
    val pairingInput: String = "",
    val pairHost: String = "",
    val pairWire: String = "",
    val pairOta: String = "",
    val pairToken: String = "",
    val pairingError: String? = null,
    val conn: ConnState = ConnState.Idle,
    val connError: String? = null,
    val daemonVersion: String = "",
    val hostWireVersion: Int = 0,
    val authOk: Boolean = false,
    val board: BoardSnap = BoardSnap(emptyList(), emptyList(), emptyList(), emptyList()),
    val rows: List<VisibleRow> = emptyList(),
    val filter: BoardFilter = BoardFilter.NeedsYou,
    val query: String = "",
    val searchOpen: Boolean = false,
    val card: CardSnap? = null,
    val cardError: String? = null,
    val cardTab: Int = 0,
    val plan: PlanSnap? = null,
    val planRev: Long? = null,
    val reviews: Map<String, ReviewSnap> = emptyMap(),
    val reviewLoading: Set<String> = emptySet(),
    val expandedJobId: String? = null,
    val askDraft: AskDraft = AskDraft(),
    val calendarMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val calendarEntries: List<CalendarEntry> = emptyList(),
    val calendarError: String? = null,
    val formEntry: CalendarEntry? = null,
    val linkEntryId: String? = null,
    val busy: String? = null,
    val banner: String? = null,
    val bannerIsError: Boolean = false,
    val inboxOpen: Boolean = false,
    val inboxDraft: String = "",
    val askCard: CardSnap? = null,
    val askKind: dev.keel.wire.TargetKind = dev.keel.wire.TargetKind.Item,
    val askTargetId: String = "",
    val modal: ConfirmAction? = null,
    val sheet: String? = null,
    val installedCode: Long = 0,
    val installedName: String = "",
    val hostRelease: OtaRelease? = null,
    val otaBusy: Boolean = false,
    val otaProgress: String = "",
    val otaError: String? = null,
)

class KeelViewModel(app: Application) : AndroidViewModel(app) {
    private val store = PairingStore(app)
    private val prefs = app.getSharedPreferences("keel_ui", 0)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var client: KeelWireClient? = null
    private var pollJob: Job? = null
    private var cardJob: Job? = null

    init {
        _state.update {
            it.copy(
                installedCode = AppUpdate.installedCode(app),
                installedName = AppUpdate.installedName(app),
                paired = store.paired(),
                hostName = store.hostName,
                wireUrl = store.wireUrl,
                otaUrl = store.otaUrl,
                token = store.token,
                screen = if (store.paired()) Screen.Board else Screen.Pairing,
            )
        }
        if (store.paired()) {
            reconnect()
            checkUpdate(silent = true)
        }
    }

    private fun isDebuggable(): Boolean =
        (getApplication<Application>().applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun pairingConfig(): PairingConfig? {
        val s = _state.value
        if (s.wireUrl.isBlank() || s.token.isBlank()) return null
        return PairingConfig(s.hostName.ifBlank { "keel" }, s.wireUrl, s.otaUrl, s.token)
    }

    private fun makeClient(): KeelWireClient? {
        val cfg = pairingConfig() ?: return null
        client?.let { return it }
        val created = KeelWireClient(cfg, allowPlaintext = isDebuggable())
        client = created
        return created
    }

    fun onPairingInput(value: String) = _state.update { it.copy(pairingInput = value, pairingError = null) }
    fun onPairHost(value: String) = _state.update { it.copy(pairHost = value, pairingError = null) }
    fun onPairWire(value: String) = _state.update { it.copy(pairWire = value, pairingError = null) }
    fun onPairOta(value: String) = _state.update { it.copy(pairOta = value, pairingError = null) }
    fun onPairToken(value: String) = _state.update { it.copy(pairToken = value, pairingError = null) }

    fun startScan() = _state.update { it.copy(screen = Screen.Scan) }
    fun cancelScan() = _state.update { it.copy(screen = if (it.paired) Screen.Board else Screen.Pairing) }
    fun showPairing() = _state.update { it.copy(screen = Screen.Pairing) }

    fun onQr(raw: String) {
        val parsed = PairingParser.parse(raw)
        if (parsed == null) {
            _state.update { it.copy(screen = Screen.Pairing, pairingError = "not a Keel pairing QR") }
            return
        }
        _state.update {
            it.copy(
                screen = Screen.Pairing,
                pairingInput = raw,
                hostName = parsed.hostName,
                wireUrl = parsed.wireUrl,
                otaUrl = parsed.otaUrl,
                token = parsed.token,
                pairHost = parsed.hostName,
                pairWire = parsed.wireUrl,
                pairOta = parsed.otaUrl,
                pairToken = parsed.token,
                pairingError = null,
            )
        }
    }

    fun pairManual() {
        val st = _state.value
        val raw = st.pairingInput.trim()
        val manualWire = st.pairWire.trim()
        val manualToken = st.pairToken.trim()
        val parsed = if (manualWire.isNotEmpty() || manualToken.isNotEmpty()) {
            val wire = PairingParser.normalizeWire(manualWire)
            if (wire == null || manualToken.isBlank()) null else PairingConfig(
                st.pairHost.ifBlank { "keel" }, wire, st.pairOta.trim(), manualToken,
            )
        } else if (raw.startsWith("{")) {
            PairingParser.parse(raw)
        } else {
            null
        }
        if (parsed == null) {
            _state.update { it.copy(pairingError = "paste keel pair JSON, scan the QR, or fill wire URL and token") }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    hostName = parsed.hostName,
                    wireUrl = parsed.wireUrl,
                    otaUrl = parsed.otaUrl,
                    token = parsed.token,
                    pairingError = null,
                    conn = ConnState.Connecting,
                )
            }
            client?.let { runCatching { it.close() } }
            client = null
            val test = makeClient()
            if (test == null) {
                _state.update { it.copy(pairingError = "missing wire URL or token") }
                return@launch
            }
            try {
                test.call(Request.Ping)
                val info = test.authInfo
                store.save(parsed.hostName, parsed.wireUrl, parsed.otaUrl, parsed.token)
                _state.update {
                    it.copy(
                        paired = true,
                        screen = Screen.Board,
                        conn = ConnState.Live,
                        authOk = true,
                        hostWireVersion = info?.wireVersion ?: 0,
                        daemonVersion = info?.daemonVersion ?: "",
                        connError = null,
                    )
                }
                startPolling()
                refreshBoard()
                checkUpdate(silent = true)
            } catch (err: Exception) {
                _state.update { it.copy(pairingError = err.message ?: "pairing failed") }
                handleFailure(err)
            }
        }
    }

    fun forgetHost() {
        pollJob?.cancel(); cardJob?.cancel()
        viewModelScope.launch {
            client?.let { runCatching { it.close() } }
            client = null
        }
        store.clear()
        _state.value = UiState(
            screen = Screen.Pairing,
            installedCode = AppUpdate.installedCode(getApplication()),
            installedName = AppUpdate.installedName(getApplication()),
        )
    }

    fun reconnect() {
        viewModelScope.launch {
            _state.update { it.copy(conn = ConnState.Connecting, connError = null) }
            try {
                client?.let { runCatching { it.close() } }
                client = null
                val live = makeClient() ?: run {
                    _state.update { it.copy(conn = ConnState.Idle, connError = "missing pairing") }
                    return@launch
                }
                live.call(Request.Ping)
                val info = live.authInfo
                _state.update {
                    it.copy(
                        conn = ConnState.Live,
                        authOk = true,
                        hostWireVersion = info?.wireVersion ?: 0,
                        daemonVersion = info?.daemonVersion ?: "",
                        connError = null,
                    )
                }
                startPolling()
                refreshBoard()
            } catch (err: Exception) {
                handleFailure(err)
            }
        }
    }

    private fun handleFailure(err: Exception) {
        val mapped = when (err) {
            is WireCallError.Unauthorized -> {
                _state.update {
                    it.copy(conn = ConnState.Unauthorized, connError = "token rejected; re-pair with keel pair")
                }
                return
            }
            is WireCallError.VersionMismatch -> {
                _state.update {
                    it.copy(
                        conn = ConnState.VersionMismatch,
                        hostWireVersion = err.hostVersion,
                        connError = "wire v${err.hostVersion} on host; app expects v7 — update Keel",
                    )
                }
                return
            }
            is WireCallError.Proto -> err.message ?: "daemon error"
            else -> err.message ?: "connection failed"
        }
        _state.update { it.copy(conn = ConnState.Reconnecting, connError = mapped) }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(2000)
                if (_state.value.screen == Screen.Board && _state.value.sheet == null && _state.value.modal == null && _state.value.busy == null) {
                    refreshBoard(silent = true)
                }
            }
        }
    }

    fun refreshBoard(silent: Boolean = false) {
        if (!silent && _state.value.busy == "board") return
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            try {
                if (!silent) _state.update { it.copy(busy = "board") }
                val response = live.call(Request.Board)
                val snap = (response as? Response.Board)?.snap ?: return@launch
                _state.update {
                    val rows = visibleRows(snap, it.filter, it.query)
                    it.copy(
                        board = snap,
                        rows = rows,
                        conn = ConnState.Live,
                        connError = null,
                        busy = if (it.busy == "board") null else it.busy,
                    )
                }
                val open = _state.value.card
                if (open != null) {
                    val moved = snap.items.firstOrNull { it.id == open.id }
                    if (moved != null && (moved.state != open.state || moved.updatedAt != open.updatedAt)) {
                        loadCard(open.id, silent = true)
                    }
                }
            } catch (err: Exception) {
                _state.update { it.copy(busy = if (it.busy == "board") null else it.busy) }
                handleFailure(err)
            }
        }
    }

    fun setFilter(filter: BoardFilter) = _state.update {
        it.copy(filter = filter, rows = visibleRows(it.board, filter, it.query))
    }

    fun setQuery(query: String) = _state.update {
        it.copy(query = query, rows = visibleRows(it.board, it.filter, query))
    }

    fun toggleSearch() = _state.update { it.copy(searchOpen = !it.searchOpen, query = if (it.searchOpen) "" else it.query) }

    fun openCard(id: String) {
        _state.update {
            it.copy(
                screen = Screen.Card,
                cardError = null,
                cardTab = 0,
                plan = null,
                planRev = null,
                reviews = emptyMap(),
                reviewLoading = emptySet(),
                expandedJobId = null,
                askDraft = AskDraft(),
                sheet = null,
                modal = null,
                banner = null,
            )
        }
        loadCard(id)
    }

    fun backToBoard() {
        cardJob?.cancel()
        _state.update { it.copy(screen = Screen.Board, card = null, sheet = null, modal = null) }
        refreshBoard(silent = true)
    }

    fun loadCard(id: String, silent: Boolean = false) {
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            try {
                val response = live.call(Request.Card(id))
                val card = (response as? Response.Card)?.snap ?: return@launch
                _state.update {
                    val changedAsk = it.card?.let { old -> old.id != card.id || old.ask != card.ask } ?: true
                    val draft = if (changedAsk) AskDraft() else it.askDraft
                    it.copy(
                        card = card,
                        cardError = null,
                        conn = ConnState.Live,
                        askDraft = draft,
                        plan = if (it.plan != null && it.plan?.id == card.id && it.planRev == it.plan?.rev) it.plan else if (it.planRev == null) it.plan else null,
                    )
                }
            } catch (err: Exception) {
                _state.update { it.copy(cardError = err.message ?: "card load failed") }
                handleFailure(err)
            }
        }
    }

    fun selectTab(tab: Int) {
        _state.update { it.copy(cardTab = tab) }
        val card = _state.value.card ?: return
        if (tab == 1 && card.hasPlan && _state.value.plan == null) loadPlan(card.id, null)
    }

    fun loadPlan(id: String, rev: Long?) {
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            try {
                val response = live.call(Request.Plan(id, rev))
                val plan = (response as? Response.Plan)?.snap ?: return@launch
                _state.update { it.copy(plan = plan, planRev = plan.rev) }
            } catch (err: Exception) {
                _state.update { it.copy(banner = err.message ?: "plan load failed", bannerIsError = true) }
            }
        }
    }

    fun toggleJob(jobId: String) {
        _state.update { it.copy(expandedJobId = if (it.expandedJobId == jobId) null else jobId) }
        if (_state.value.expandedJobId == jobId) {
            val job = _state.value.card?.jobs?.firstOrNull { it.id == jobId }
            if (job?.hasReview == true) loadReview(jobId)
        }
    }

    fun loadReview(jobId: String) {
        val card = _state.value.card ?: return
        if (_state.value.reviews.containsKey(jobId) || _state.value.reviewLoading.contains(jobId)) return
        viewModelScope.launch {
            _state.update { it.copy(reviewLoading = it.reviewLoading + jobId) }
            val live = makeClient() ?: return@launch
            try {
                val response = live.call(Request.Review(card.id, jobId))
                val review = (response as? Response.Review)?.snap
                _state.update {
                    it.copy(
                        reviews = if (review != null) it.reviews + (jobId to review) else it.reviews,
                        reviewLoading = it.reviewLoading - jobId,
                    )
                }
            } catch (err: Exception) {
                _state.update { it.copy(reviewLoading = it.reviewLoading - jobId, bannerIsError = true, banner = err.message ?: "review failed") }
            }
        }
    }

    fun runAction(request: Request, label: String, after: () -> Unit = {}) {
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            _state.update { it.copy(busy = label) }
            try {
                val response = live.call(request)
                val done = response as? Response.Done
                _state.update {
                    it.copy(
                        busy = null,
                        banner = done?.detail?.ifBlank { "$label ok" } ?: "$label ok",
                        bannerIsError = false,
                    )
                }
                after()
                refreshBoard(silent = true)
                val id = _state.value.card?.id
                if (id != null && _state.value.screen == Screen.Card) loadCard(id, silent = true)
            } catch (err: Exception) {
                _state.update { it.copy(busy = null, banner = err.message ?: "$label failed", bannerIsError = true) }
                if ((err as? WireCallError.Proto)?.error?.let { e -> e is dev.keel.wire.ProtoError.Failed && e.status == 409 } == true) {
                    refreshBoard(silent = true)
                }
                handleFailure(err)
            }
        }
    }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    // ---- Confirmation / sheets ----
    fun requestConfirm(action: ConfirmAction) = _state.update { it.copy(modal = action) }
    fun dismissModal() = _state.update { it.copy(modal = null) }
    fun confirmModal() {
        val action = _state.value.modal ?: return
        _state.update { it.copy(modal = null) }
        runAction(action.request, action.title)
    }

    fun openInbox() = _state.update { it.copy(inboxOpen = true, inboxDraft = "") }
    fun closeInbox() = _state.update { it.copy(inboxOpen = false) }
    fun setInboxDraft(value: String) = _state.update { it.copy(inboxDraft = value.take(32 * 1024)) }
    fun submitInbox() {
        val text = _state.value.inboxDraft.trim()
        if (text.isEmpty()) return
        _state.update { it.copy(inboxOpen = false, inboxDraft = "") }
        runAction(Request.Inbox(text), "inbox")
    }

    fun openAskFor(
        cardId: String,
        permitKind: dev.keel.wire.TargetKind? = null,
        permitId: String? = null,
    ) {
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            try {
                val response = live.call(Request.Card(cardId))
                val card = (response as? Response.Card)?.snap ?: return@launch
                val ask = card.ask
                if (ask == null) {
                    _state.update { it.copy(banner = "no question on card", bannerIsError = true) }
                    return@launch
                }
                val foundPermit = _state.value.board.permits.firstOrNull {
                    it.itemId == card.id || (it.kind == TargetKind.Item && it.id == card.id)
                }
                _state.update {
                    it.copy(
                        askCard = card,
                        askKind = permitKind ?: foundPermit?.kind ?: TargetKind.Item,
                        askTargetId = permitId ?: foundPermit?.id ?: card.id,
                        sheet = "ask",
                        askDraft = AskDraft(
                            partPicks = ask.parts.map { mutableListOf<String>() },
                            others = ask.parts.map { "" },
                            notes = "",
                        ),
                    )
                }
            } catch (err: Exception) {
                _state.update { it.copy(banner = err.message ?: "ask load failed", bannerIsError = true) }
            }
        }
    }

    fun closeSheet() = _state.update {
        it.copy(sheet = null, askCard = null, linkEntryId = null, formEntry = null)
    }

    fun answerShortcut(kind: dev.keel.wire.TargetKind, targetId: String, itemId: String, option: String) {
        runAction(
            Request.Answer(kind, targetId, listOf(listOf(option)), listOf(""), ""),
            "answer",
        )
    }

    fun toggleAskPick(partIdx: Int, option: String, multi: Boolean) {
        _state.update { st ->
            val picks = st.askDraft.partPicks.map { it.toMutableList() }.toMutableList()
            val current = picks[partIdx]
            if (multi) {
                if (current.contains(option)) current.remove(option) else current.add(option)
            } else {
                current.clear(); current.add(option)
            }
            st.copy(askDraft = st.askDraft.copy(partPicks = picks))
        }
    }

    fun setAskOther(partIdx: Int, value: String) = _state.update { st ->
        val others = st.askDraft.others.toMutableList(); others[partIdx] = value
        st.copy(askDraft = st.askDraft.copy(others = others))
    }

    fun setAskNotes(value: String) = _state.update { st ->
        st.copy(askDraft = st.askDraft.copy(notes = value))
    }

    fun submitAsk() {
        val card = _state.value.askCard ?: return
        val ask = card.ask ?: return
        val draft = _state.value.askDraft
        val kind = _state.value.askKind
        val targetId = _state.value.askTargetId.ifBlank { card.id }
        val picks = mutableListOf<List<String>>()
        val others = mutableListOf<String>()
        for ((idx, part) in ask.parts.withIndex()) {
            val selected = draft.partPicks.getOrNull(idx).orEmpty().toList()
            val other = draft.others.getOrNull(idx).orEmpty().trim()
            if (selected.isEmpty() && other.isEmpty()) {
                _state.update { it.copy(banner = "answer part ${idx + 1}", bannerIsError = true) }
                return
            }
            picks += selected.filter { it.isNotBlank() }
            others += other
        }
        val notes = draft.notes
        _state.update { it.copy(sheet = null, askCard = null) }
        runAction(Request.Answer(kind, targetId, picks, others, notes), "answer")
    }

    fun runPermit(kind: dev.keel.wire.TargetKind, id: String, choice: String) {
        runAction(Request.Permit(kind, id, choice), "permit")
    }

    fun openCardAction(kind: String) {
        val card = _state.value.card ?: return
        when (kind) {
            "approve" -> runAction(Request.Approve(card.id), "approve")
            "apply" -> requestConfirm(ConfirmAction("Apply ops change", card.opsNote ?: card.summary.ifBlank { "Apply this change?" }, "Apply", request = Request.Apply(card.id)))
            "reject" -> openRejectSheet()
            "merge" -> requestConfirm(ConfirmAction("Merge card", "Merge local branch for ${card.title}?", "Merge", request = Request.Merge(card.id)))
            "resolve_pr" -> requestConfirm(ConfirmAction("Resolve PR", "Resolve pull-request conflict for ${card.title}?", "Resolve PR", request = Request.ResolvePr(card.id)))
            "retry_needs" -> requestConfirm(ConfirmAction("Retry needs step", "Run the next needs retry for ${card.title}?", "Retry", request = Request.RetryNeeds(card.id)))
            "reopen" -> requestConfirm(ConfirmAction("Reopen card", "Reopen done ops card ${card.title}?", "Reopen", request = Request.Reopen(card.id)))
            "drop" -> requestConfirm(ConfirmAction("Drop card", "Type the drop word to remove ${card.title}.", "Drop", requireText = card.dropWord, request = Request.Drop(card.id, card.dropWord ?: "")))
        }
    }

    fun openRejectSheet() {
        if (_state.value.card == null) return
        _state.update { it.copy(sheet = "reject") }
    }

    fun submitReject(text: String) {
        val card = _state.value.card ?: return
        val note = text.trim()
        if (note.isEmpty()) return
        _state.update { it.copy(sheet = null) }
        runAction(Request.Reject(card.id, note), "reject")
    }

    fun openRepoSheet() {
        val card = _state.value.card ?: return
        if (!card.repoOpen) return
        _state.update { it.copy(sheet = "repo") }
    }

    fun submitRepo(repo: String, branch: String) {
        val card = _state.value.card ?: return
        _state.update { it.copy(sheet = null) }
        runAction(Request.Repo(card.id, repo.trim(), branch.trim()), "repo")
    }

    fun openNoteSheet() {
        val card = _state.value.card ?: return
        if (!card.commentOpen) return
        _state.update { it.copy(sheet = "note") }
    }

    fun submitNote(text: String) {
        val card = _state.value.card ?: return
        if (text.isBlank()) return
        _state.update { it.copy(sheet = null) }
        runAction(Request.Note(card.id, text.trim()), "note")
    }

    fun openReturnSheet(jobId: String) = _state.update { it.copy(sheet = "return:$jobId") }
    fun submitReturn(jobId: String, text: String) {
        val card = _state.value.card ?: return
        if (text.isBlank()) return
        _state.update { it.copy(sheet = null) }
        runAction(Request.Return(card.id, jobId, text.trim()), "return")
    }

    fun openComposeSheet() = _state.update { it.copy(sheet = "compose") }
    fun submitCompose(text: String, to: dev.keel.wire.ReplyTo?) {
        val card = _state.value.card ?: return
        if (text.isBlank()) return
        _state.update { it.copy(sheet = null) }
        runAction(Request.Compose(card.id, text.trim(), to), "compose")
    }

    fun sendMessage(messageId: String, text: String) {
        val card = _state.value.card ?: return
        val draft = text.trim()
        if (draft.isEmpty()) return
        requestConfirm(ConfirmAction("Send Teams reply", "Send reply to Teams for ${card.title}: $draft", "Send", request = Request.Send(card.id, messageId, draft)))
    }

    fun discardMessage(messageId: String) {
        val card = _state.value.card ?: return
        requestConfirm(ConfirmAction("Discard draft", "Discard this Teams draft?", "Discard", request = Request.Discard(card.id, messageId)))
    }

    fun acceptJob(jobId: String) {
        val card = _state.value.card ?: return
        runAction(Request.Accept(card.id, jobId), "accept")
    }

    fun fixJob(jobId: String) {
        val card = _state.value.card ?: return
        runAction(Request.Fix(card.id, jobId), "fix")
    }

    fun acceptAllReady() {
        val card = _state.value.card ?: return
        val jobs = card.jobs.filter { it.canAccept }
        if (jobs.size <= 1) return
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            _state.update { it.copy(busy = "accept-all") }
            try {
                for (job in jobs) live.call(Request.Accept(card.id, job.id))
                _state.update { it.copy(busy = null, banner = "accepted ${jobs.size} jobs", bannerIsError = false) }
                loadCard(card.id, silent = true)
                refreshBoard(silent = true)
            } catch (err: Exception) {
                _state.update { it.copy(busy = null, banner = err.message ?: "accept failed", bannerIsError = true) }
                handleFailure(err)
            }
        }
    }

    // ---- Calendar ----
    fun openCalendar() {
        _state.update { it.copy(screen = Screen.Calendar, calendarError = null) }
        refreshCalendar()
    }

    fun setCalendarMonth(month: YearMonth) {
        _state.update {
            val current = it.selectedDate
            val sameMonth = YearMonth.from(current) == month
            val nextDate = if (sameMonth) current else month.atDay(current.dayOfMonth.coerceAtMost(month.lengthOfMonth()))
            it.copy(calendarMonth = month, selectedDate = nextDate)
        }
        refreshCalendar()
    }

    fun selectCalendarDate(date: LocalDate) = _state.update {
        val changedMonth = YearMonth.from(it.selectedDate) != YearMonth.from(date)
        it.copy(
            selectedDate = date,
            calendarMonth = YearMonth.from(date),
            calendarEntries = if (changedMonth) it.calendarEntries else it.calendarEntries,
        )
    }

    fun refreshCalendar() {
        val month = _state.value.calendarMonth
        val from = month.atDay(1).toString()
        val to = month.atEndOfMonth().toString()
        viewModelScope.launch {
            val live = makeClient() ?: return@launch
            try {
                val response = live.call(Request.Calendar(from, to))
                val entries = (response as? Response.Calendar)?.entries ?: emptyList()
                _state.update { it.copy(calendarEntries = entries, calendarError = null) }
            } catch (err: Exception) {
                _state.update { it.copy(calendarError = err.message ?: "calendar load failed") }
                handleFailure(err)
            }
        }
    }

    fun openCalendarForm(entry: CalendarEntry?) = _state.update {
        it.copy(formEntry = entry, sheet = "calendar-form")
    }

    fun saveCalendar(form: CalendarDraft) {
        _state.update { it.copy(sheet = null, formEntry = null) }
        val id = form.id
        val request = if (id == null) Request.CalendarAdd(form) else Request.CalendarUpdate(id, form)
        runAction(request, "calendar") { refreshCalendar() }
    }

    fun toggleCalendarDone(entry: CalendarEntry) {
        runAction(Request.CalendarDone(entry.id, !entry.done), "calendar") { refreshCalendar() }
    }

    fun requestCalendarDelete(entry: CalendarEntry) {
        requestConfirm(ConfirmAction("Delete calendar entry", "Delete \"${entry.title}\"?", "Delete", request = Request.CalendarDelete(entry.id)))
    }

    fun deleteCalendar(entry: CalendarEntry) {
        _state.update { it.copy(modal = null) }
        runAction(Request.CalendarDelete(entry.id), "calendar") { refreshCalendar() }
    }

    fun openCalendarLink(entryId: String) = _state.update { it.copy(sheet = "calendar-link", linkEntryId = entryId) }

    fun linkCalendarCard(entryId: String, itemId: String) {
        _state.update { it.copy(sheet = null, linkEntryId = null) }
        runAction(Request.CalendarLink(entryId, itemId), "link") { refreshCalendar() }
    }

    fun linkCalendarCardToExisting(entry: CalendarEntry, itemId: String) = linkCalendarCard(entry.id, itemId)

    fun unlinkCalendar(entryId: String, itemId: String) {
        runAction(Request.CalendarUnlink(entryId, itemId), "unlink") { refreshCalendar() }
    }

    // ---- OTA ----
    fun openSettings() {
        _state.update { it.copy(screen = Screen.Settings) }
        checkUpdate(silent = false)
    }

    fun openBoard() {
        _state.update { it.copy(screen = Screen.Board) }
        refreshBoard(silent = true)
    }

    fun checkUpdate(silent: Boolean = false) {
        val s = _state.value
        if (s.otaUrl.isBlank()) {
            if (!silent) _state.update { it.copy(otaError = "no OTA URL in pairing") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val rel = OtaClient.fetchLatest(s.otaUrl, s.token)
                _state.update {
                    it.copy(
                        hostRelease = rel,
                        otaError = if (rel == null) "could not reach OTA endpoint" else null,
                    )
                }
            } catch (err: Exception) {
                _state.update { it.copy(otaError = err.message ?: "OTA check failed") }
            }
        }
    }

    fun installUpdate() {
        val app = getApplication<Application>()
        val s = _state.value
        val rel = s.hostRelease ?: return
        if (!rel.available || rel.versionCode <= s.installedCode) return
        if (AppUpdate.needsUnknownSources(app)) {
            AppUpdate.openUnknownSources(app)
            _state.update { it.copy(otaError = "allow install unknown apps for Keel, then tap install again") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(otaBusy = true, otaProgress = "", otaError = null) }
            val dest = AppUpdate.cacheApk(app)
            try {
                OtaClient.downloadApk(s.otaUrl, s.token, dest) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    _state.update { it.copy(otaProgress = "$pct%") }
                }
                val expected = rel.sha256?.lowercase()
                val actual = AppUpdate.sha256(dest)
                if (expected.isNullOrBlank() || expected.length != 64 || expected != actual) {
                    dest.delete()
                    _state.update { it.copy(otaBusy = false, otaError = "APK SHA-256 verification failed") }
                    return@launch
                }
                _state.update { it.copy(otaBusy = false, otaProgress = "") }
                AppUpdate.promptInstall(app, dest)
            } catch (err: Exception) {
                dest.delete()
                _state.update { it.copy(otaBusy = false, otaError = err.message ?: "download failed") }
            }
        }
    }
}
