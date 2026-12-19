package dev.keel.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.activity.compose.BackHandler
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import dev.keel.core.BoardFilter
import dev.keel.core.CardEligibility
import dev.keel.core.VisibleRow
import dev.keel.core.cardEligibility
import dev.keel.core.stateLabel
import dev.keel.wire.Ask
import dev.keel.wire.BoardRow
import dev.keel.wire.CalendarDraft
import dev.keel.wire.CalendarEntry
import dev.keel.wire.CardSnap
import dev.keel.wire.JobRow
import dev.keel.wire.PermitMark
import dev.keel.wire.PlanSnap
import dev.keel.wire.TargetKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun KeelApp(vm: KeelViewModel, st: UiState) {
    val canBack = st.modal != null || st.inboxOpen || st.sheet != null ||
        st.screen == Screen.Scan || st.screen == Screen.Card ||
        st.screen == Screen.Calendar || st.screen == Screen.Settings
    BackHandler(enabled = canBack) {
        when {
            st.modal != null -> vm.dismissModal()
            st.inboxOpen -> vm.closeInbox()
            st.sheet != null -> vm.closeSheet()
            st.screen == Screen.Scan -> vm.cancelScan()
            st.screen == Screen.Card -> vm.backToBoard()
            else -> vm.openBoard()
        }
    }
    when (st.screen) {
        Screen.Pairing -> PairingScreen(vm, st)
        Screen.Scan -> ScanQrScreen(onResult = vm::onQr, onCancel = vm::cancelScan)
        Screen.Board -> BoardScreen(vm, st)
        Screen.Card -> CardScreen(vm, st)
        Screen.Calendar -> CalendarScreen(vm, st)
        Screen.Settings -> SettingsScreen(vm, st)
    }
    st.modal?.let { action ->
        ConfirmDialog(action, onConfirm = vm::confirmModal, onDismiss = vm::dismissModal)
    }
    if (st.inboxOpen) InboxSheet(vm, st)
    if (st.sheet == "ask") AskSheet(vm, st)
    if (st.sheet == "repo") RepoSheet(vm, st)
    if (st.sheet == "note") NoteSheet(vm, st)
    if (st.sheet == "reject") RejectSheet(vm, st)
    if (st.sheet?.startsWith("return:") == true) ReturnSheet(vm, st)
    if (st.sheet == "compose") ComposeSheet(vm, st)
    if (st.sheet == "calendar-form") CalendarFormSheet(vm, st)
    if (st.sheet == "calendar-link") CalendarLinkSheet(vm, st)
}

@Composable
private fun ScreenShell(
    title: String,
    vm: KeelViewModel,
    st: UiState,
    left: (@Composable () -> Unit)? = null,
    right: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier.fillMaxWidth().background(ChromeBg).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (left != null) left()
            Text(
                title,
                color = Fg,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            if (right != null) right()
        }
        ConnBar(st, vm)
        if (st.banner != null) {
            Row(
                Modifier.fillMaxWidth().background(if (st.bannerIsError) Color(0xFF3A1A1E) else Color(0xFF1E2E1A)).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(st.banner, color = if (st.bannerIsError) Red else Green, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                ChromeTap("x", FgDim, onClick = vm::dismissBanner)
            }
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun ConnBar(st: UiState, vm: KeelViewModel) {
    val (label, color) = when (st.conn) {
        ConnState.Live -> "live ${st.daemonVersion}" to Green
        ConnState.Connecting -> "connecting" to Amber
        ConnState.Reconnecting -> "reconnecting" to Amber
        ConnState.VersionMismatch -> "wire v${st.hostWireVersion} != 7" to Red
        ConnState.Unauthorized -> "unauthorized" to Red
        ConnState.Idle -> "idle" to FgDim
    }
    Row(
        Modifier.fillMaxWidth().background(Bg).padding(horizontal = 10.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("● $label", color = color, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        if (st.connError != null) Text(st.connError, color = Red, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ChromeTap("reconnect", Cyan, onClick = vm::reconnect)
    }
}

@Composable
fun PairingScreen(vm: KeelViewModel, st: UiState) {
    val ctx = LocalContext.current
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startScan()
    }
    Column(
        Modifier.fillMaxSize().background(Bg).padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Keel", color = Green, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        Text("pair with a host", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        Button(
            onClick = {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) vm.startScan()
                else camPerm.launch(Manifest.permission.CAMERA)
            },
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg),
        ) { Text("scan QR", fontFamily = FontFamily.Monospace) }
        Text("or paste keel pair JSON / fill fields", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        OutlinedTextField(
            value = st.pairingInput,
            onValueChange = vm::onPairingInput,
            label = { Text("pairing JSON", fontFamily = FontFamily.Monospace) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        )
        OutlinedTextField(
            value = st.pairHost,
            onValueChange = vm::onPairHost,
            label = { Text("host name", fontFamily = FontFamily.Monospace) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        )
        OutlinedTextField(
            value = st.pairWire,
            onValueChange = vm::onPairWire,
            label = { Text("wire URL (tls://host:7432)", fontFamily = FontFamily.Monospace) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        )
        OutlinedTextField(
            value = st.pairOta,
            onValueChange = vm::onPairOta,
            label = { Text("OTA URL (https://host:8445)", fontFamily = FontFamily.Monospace) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        )
        OutlinedTextField(
            value = st.pairToken,
            onValueChange = vm::onPairToken,
            label = { Text("token", fontFamily = FontFamily.Monospace) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        )
        Button(onClick = vm::pairManual, modifier = Modifier.fillMaxWidth()) {
            Text("pair", fontFamily = FontFamily.Monospace)
        }
        if (st.pairingError != null) Text(st.pairingError, color = Red, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Text("host command: keel pair", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
    }
}

@Composable
fun BoardScreen(vm: KeelViewModel, st: UiState) {
    ScreenShell(
        title = "${st.hostName.ifBlank { "keel" }}  board",
        vm = vm,
        st = st,
        left = { ChromeTap("cal", Cyan, onClick = vm::openCalendar) },
        right = {
            if (st.hostRelease?.let { it.available && it.versionCode > st.installedCode } == true) {
                ChromeTap("update ${st.hostRelease.versionName}", Amber, onClick = vm::openSettings)
            }
            ChromeTap("+", Green, onClick = vm::openInbox)
            ChromeTap("set", FgDim, onClick = vm::openSettings)
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            LazyRow(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(BoardFilter.values()) { filter ->
                    val selected = filter == st.filter
                    Text(
                        filter.label,
                        color = if (selected) Bg else Fg,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .background(if (selected) Green else BgRaised, RoundedCornerShape(4.dp))
                            .clickable { vm.setFilter(filter) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                item { ChromeTap(if (st.searchOpen) "search x" else "search", Cyan, onClick = vm::toggleSearch) }
            }
            if (st.searchOpen) {
                OutlinedTextField(
                    value = st.query,
                    onValueChange = vm::setQuery,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    singleLine = true,
                    placeholder = { Text("title search", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                )
            }
            if (st.rows.isEmpty()) {
                Text("nothing here", color = FgDim, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(16.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(st.rows, key = { it.id + ":" + (it.isPermit) }) { row ->
                    BoardRowItem(row, vm, st)
                }
            }
        }
    }
}

@Composable
private fun BoardRowItem(row: VisibleRow, vm: KeelViewModel, st: UiState) {
    Column(
        Modifier.fillMaxWidth()
            .border(width = 0.5.dp, color = Line)
            .clickable {
                val parentId = row.itemId ?: row.id
                val p = row.permit
                if (row.isPermit && p != null && p.permitKind == "ask") vm.openAskFor(parentId, p.kind, p.id)
                else vm.openCard(parentId)
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.mark, color = if (row.mark == "!") Red else if (row.mark == "*") Amber else FgDim, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.width(16.dp))
            Text(stateLabel(row.state), color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.title, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (row.project != null) Text("#${row.project}", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        if (row.detail.isNotBlank()) {
            Text(row.detail, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp))
        }
        val permit = row.permit
        val cardRow = row.row
        if (permit != null && !row.isPermit) {
            PermitActions(permit, row.itemId ?: row.id, vm)
        } else if (row.isPermit && permit != null) {
            PermitActions(permit, row.itemId ?: row.id, vm)
        } else if (cardRow != null && (cardRow.state == "awaiting_approval" || cardRow.jobs.any { it.canAccept })) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 16.dp, top = 3.dp)) {
                if (cardRow.state == "awaiting_approval") {
                    ChromeTap("open", Amber, onClick = { vm.openCard(cardRow.id) })
                }
                if (cardRow.jobs.any { it.canAccept }) {
                    ChromeTap("review jobs", Amber, onClick = { vm.openCard(cardRow.id) })
                }
            }
        }
    }
}

@Composable
private fun PermitActions(permit: PermitMark, itemId: String, vm: KeelViewModel) {
    Row(
        Modifier.padding(start = 16.dp, top = 3.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (permit.permitKind == "ask") {
            if (permit.options.isNotEmpty()) {
                permit.options.forEach { option ->
                    ChromeTap(option.take(16), Green, onClick = {
                        vm.runAction(
                            dev.keel.wire.Request.Answer(permit.kind, permit.id, listOf(listOf(option)), listOf(""), ""),
                            "answer",
                        )
                    })
                }
                ChromeTap("more", Cyan, onClick = { vm.openAskFor(itemId, permit.kind, permit.id) })
            } else {
                ChromeTap("open question", Cyan, onClick = { vm.openAskFor(itemId, permit.kind, permit.id) })
            }
        } else {
            if (permit.permitKind == "question" && permit.options.isNotEmpty()) {
                permit.options.forEach { option ->
                    ChromeTap(option.take(16), Green, onClick = { vm.runPermit(permit.kind, permit.id, option) })
                }
            } else {
                ChromeTap("allow", Green, onClick = { vm.runPermit(permit.kind, permit.id, "y") })
                ChromeTap("deny", Red, onClick = { vm.runPermit(permit.kind, permit.id, "n") })
                ChromeTap("always", Amber, onClick = { vm.runPermit(permit.kind, permit.id, "A") })
            }
        }
    }
}

@Composable
private fun TextPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = modifier)
}

@Composable
fun CardScreen(vm: KeelViewModel, st: UiState) {
    val card = st.card
    ScreenShell(
        title = card?.let { "${stateLabel(it.state)} · ${it.title}" } ?: "card",
        vm = vm,
        st = st,
        left = { ChromeTap("board", Cyan, onClick = vm::backToBoard) },
        right = {
            if (card != null) {
                val elig = cardEligibility(
                    card.state, card.kind, card.opsReady, card.needs.size, card.dropWord,
                    card.prUrl, card.repoOpen, card.commentOpen,
                )
                CardHeaderActions(vm, card, elig)
            }
        },
    ) {
        if (card == null) {
            Text(st.cardError ?: "loading…", color = FgDim, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(16.dp))
            return@ScreenShell
        }
        Column(Modifier.fillMaxSize()) {
            LazyRow(Modifier.fillMaxWidth().background(ChromeBg).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("facts", "plan", "jobs", "talk", "rest")) { name ->
                    val idx = listOf("facts", "plan", "jobs", "talk", "rest").indexOf(name)
                    val selected = st.cardTab == idx
                    Text(
                        name,
                        color = if (selected) Green else FgDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clickable { vm.selectTab(idx) }.padding(horizontal = 4.dp, vertical = 3.dp),
                    )
                }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (st.cardTab) {
                    0 -> FactsTab(vm, card, st)
                    1 -> PlanTab(vm, card, st)
                    2 -> JobsTab(vm, card, st)
                    3 -> TalkTab(vm, card, st)
                    else -> RestTab(vm, card, st)
                }
            }
        }
    }
}

@Composable
private fun CardHeaderActions(vm: KeelViewModel, card: CardSnap, elig: CardEligibility) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        if (elig.canApprove) ChromeTap("approve", Green, onClick = { vm.openCardAction("approve") })
        if (elig.canApply) ChromeTap("apply", Green, onClick = { vm.openCardAction("apply") })
        if (elig.canReject) ChromeTap("reject", Red, onClick = { vm.openCardAction("reject") })
        if (elig.canMerge) ChromeTap("merge", Green, onClick = { vm.openCardAction("merge") })
        if (elig.canResolvePr) ChromeTap("resolve", Amber, onClick = { vm.openCardAction("resolve_pr") })
        if (elig.canRetryNeeds) ChromeTap("retry", Amber, onClick = { vm.openCardAction("retry_needs") })
        if (elig.canReopen) ChromeTap("reopen", Cyan, onClick = { vm.openCardAction("reopen") })
        if (elig.canDrop) ChromeTap("drop", Red, onClick = { vm.openCardAction("drop") })
        if (elig.canRepo) ChromeTap("repo", Cyan, onClick = vm::openRepoSheet)
        if (elig.canNote) ChromeTap("note", Cyan, onClick = vm::openNoteSheet)
    }
}

@Composable
private fun KV(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.width(100.dp))
        Text(value, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FactsTab(vm: KeelViewModel, card: CardSnap, st: UiState) {
    val ctx = LocalContext.current
    KV("state", stateLabel(card.state))
    KV("kind", card.kind)
    KV("project", card.project)
    KV("source", card.source)
    KV("repo", card.repo)
    KV("branch", card.targetBranch)
    KV("fixer", card.fixer)
    KV("drop word", card.dropWord)
    KV("worktree", card.integrateWorktree)
    KV("created", card.createdAt)
    KV("updated", card.updatedAt)
    for (pair in listOf(card.prUrl, card.link)) {
        if (!pair.isNullOrBlank()) {
            Text(
                pair,
                color = Cyan,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pair))) }
                },
            )
        }
    }
    card.fileNote?.let { Text(it, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
    for (item in card.failures) {
        Text("fail ${item.title}: ${item.text}", color = Red, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
    for (item in card.results) {
        Text("result ${item.title}: ${item.text}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

@Composable
private fun PlanTab(vm: KeelViewModel, card: CardSnap, st: UiState) {
    if (!card.hasPlan) {
        Text("no plan", color = FgDim, fontFamily = FontFamily.Monospace)
        return
    }
    val plan: PlanSnap? = st.plan
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("rev ${plan?.rev ?: card.planRev} of ${card.planRev}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        if ((plan?.rev ?: card.planRev) > 1) ChromeTap("prev", Cyan, onClick = { vm.loadPlan(card.id, (plan?.rev ?: card.planRev) - 1) })
        ChromeTap("current", Cyan, onClick = { vm.loadPlan(card.id, null) })
    }
    val summary = plan?.summary ?: card.summary
    if (summary.isNotBlank()) Text(summary, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    val sections = plan?.sections ?: card.sections
    for (section in sections) {
        Text(section.heading, color = Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(section.body, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
    val points = plan?.openPoints ?: card.openPoints
    if (points.any { it.status == "open" }) {
        Text("open points", color = Amber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        for (p in points.filter { it.status == "open" }) Text("? ${p.text}", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

@Composable
private fun JobCard(job: JobRow, card: CardSnap, vm: KeelViewModel, st: UiState, nested: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().border(0.5.dp, Line).padding(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.toggleJob(job.id) }) {
            Text(if (st.expandedJobId == job.id) "▾" else "▸", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.width(16.dp))
            Text("${job.kind} · ${stateLabel(job.state)}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.width(130.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(job.title, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (job.failure != null) Text("fail: ${job.failure}", color = Red, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 16.dp, top = 4.dp)) {
            if (job.canAccept) ChromeTap("accept", Green, onClick = { vm.acceptJob(job.id) })
            if (job.canFix) ChromeTap("fix", Amber, onClick = { vm.fixJob(job.id) })
            if (job.canReturn) ChromeTap("return", Red, onClick = { vm.openReturnSheet(job.id) })
            if (job.hasReview) ChromeTap("review", Cyan, onClick = {
                vm.toggleJob(job.id)
            })
        }
        if (st.expandedJobId == job.id) {
            val review = st.reviews[job.id]
            if (review == null) {
                Text(if (st.reviewLoading.contains(job.id)) "loading review…" else "no review loaded", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            } else {
                Text("verdict: ${review.verdict}", color = if (review.verdict == "approve") Green else Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                if (review.summary.isNotBlank()) Text(review.summary, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                if (review.findings.isNotBlank()) Text(review.findings, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                if (review.residual.isNotBlank()) Text("residual: ${review.residual}", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                if (review.stat.isNotBlank()) Text(review.stat, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun JobsTab(vm: KeelViewModel, card: CardSnap, st: UiState) {
    val ready = card.jobs.filter { it.canAccept }
    if (ready.size > 1) {
        Button(onClick = vm::acceptAllReady, colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg)) {
            Text("accept all ${ready.size} ready", fontFamily = FontFamily.Monospace)
        }
    }
    if (card.jobs.isEmpty() && card.planJobs.isNotEmpty()) {
        Text("planned jobs", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        for (job in card.planJobs) {
            Text("${"  ".repeat(if (job.parentId != null) 1 else 0)}· ${job.kind} ${job.title}", color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            if (job.acceptance.isNotBlank()) Text("  ${job.acceptance}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
    for (job in card.jobs) JobCard(job, card, vm, st)
}

@Composable
private fun TalkTab(vm: KeelViewModel, card: CardSnap, st: UiState) {
    if (card.paneWait != null) {
        Text("pane wait: ${card.paneWait}", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
    card.ask?.let { ask ->
        Text("question ${ask.parts.size} part(s)", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Button(onClick = { vm.openAskFor(card.id) }) { Text("answer", fontFamily = FontFamily.Monospace) }
    }
    if (card.commentOpen) Button(onClick = vm::openNoteSheet) { Text("add note", fontFamily = FontFamily.Monospace) }
    for (turn in card.turns) {
        Text("${turn.who}> ${turn.text}", color = if (turn.dim) FgDim else Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
    if (card.teamsOn || card.messages.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("teams", color = Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (card.teamsOn && card.canCompose) ChromeTap("compose", Cyan, onClick = vm::openComposeSheet)
        }
        for (message in card.messages) {
            Column(Modifier.fillMaxWidth().border(0.5.dp, Line).padding(6.dp)) {
                Text("to ${message.recipient} · ${message.state}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                Text(message.text, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                if (card.teamsOn && message.state == "draft") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChromeTap("send", Green, onClick = { vm.sendMessage(message.id, message.text) })
                        ChromeTap("discard", Red, onClick = { vm.discardMessage(message.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun RestTab(vm: KeelViewModel, card: CardSnap, st: UiState) {
    if (card.state == "awaiting_approval" && card.needs.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().border(0.5.dp, Amber).padding(8.dp)) {
            Text("NEEDS YOU", color = Amber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            for (step in card.needs) {
                Text(step.label, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                if (step.command.isNotBlank()) Text("run: ${step.command}", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                if (step.check.isNotBlank()) Text("check: ${step.check}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
            ChromeTap("done, retry", Green, onClick = { vm.openCardAction("retry_needs") })
        }
    }
    if (!card.opsNote.isNullOrBlank()) Text("ops: ${card.opsNote}", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    if (card.body.isNotBlank()) {
        Text("body", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Text(card.body, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
    val diff = card.diff
    if (!diff.isNullOrBlank()) {
        Text("diff", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Text(diff, color = MdCodeFg, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
    }
}

@Composable
private fun ConfirmDialog(action: ConfirmAction, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var typed by remember(action) { mutableStateOf("") }
    val ready = action.requireText == null || typed.trim() == action.requireText
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgRaised,
        title = { Text(action.title, color = Fg, fontFamily = FontFamily.Monospace) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(action.body, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                if (action.requireText != null) {
                    Text("type ${action.requireText}", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = ready) {
                Text(action.confirmLabel, color = if (ready) Green else FgDim, fontFamily = FontFamily.Monospace)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("cancel", color = FgDim, fontFamily = FontFamily.Monospace) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState, containerColor = Bg) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Fg, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ChromeTap("close", FgDim, onClick = onClose)
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxSheet(vm: KeelViewModel, st: UiState) {
    Sheet("quick inbox", vm::closeInbox) {
        OutlinedTextField(
            value = st.inboxDraft,
            onValueChange = vm::setInboxDraft,
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        )
        Text("${st.inboxDraft.length} / 32768", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Button(onClick = vm::submitInbox, enabled = st.inboxDraft.isNotBlank()) { Text("file card", fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun AskSheet(vm: KeelViewModel, st: UiState) {
    val card = st.askCard ?: return
    val ask = card.ask ?: return
    Sheet("question", vm::closeSheet) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((idx, part) in ask.parts.withIndex()) {
                Text(part.header, color = Amber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (part.body.isNotBlank()) Text(part.body, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                for (option in part.options) {
                    val picks = st.askDraft.partPicks.getOrNull(idx).orEmpty()
                    val chosen = picks.contains(option.label)
                    Column(
                        Modifier.fillMaxWidth()
                            .border(0.5.dp, if (chosen) Green else Line)
                            .clickable { vm.toggleAskPick(idx, option.label, part.multi) }
                            .padding(6.dp),
                    ) {
                        Text("${if (chosen) "[x]" else "[ ]"} ${option.label}", color = if (chosen) Green else Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        if (option.description.isNotBlank()) Text(option.description, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
                OutlinedTextField(
                    value = st.askDraft.others.getOrNull(idx).orEmpty(),
                    onValueChange = { vm.setAskOther(idx, it) },
                    label = { Text("other", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                )
            }
            OutlinedTextField(
                value = st.askDraft.notes,
                onValueChange = vm::setAskNotes,
                label = { Text("notes", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
            )
            Button(onClick = { vm.submitAsk() }) { Text("submit answer", fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
private fun RejectSheet(vm: KeelViewModel, st: UiState) {
    var text by remember { mutableStateOf("") }
    Sheet("reject change", vm::closeSheet) {
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, label = { Text("what to change", fontFamily = FontFamily.Monospace) })
        Button(onClick = { vm.submitReject(text) }, enabled = text.isNotBlank()) { Text("reject", fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun RepoSheet(vm: KeelViewModel, st: UiState) {
    var repo by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("main") }
    Sheet("set repo", vm::closeSheet) {
        OutlinedTextField(repo, { repo = it }, label = { Text("repo", fontFamily = FontFamily.Monospace) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(branch, { branch = it }, label = { Text("target branch", fontFamily = FontFamily.Monospace) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { vm.submitRepo(repo, branch) }, enabled = repo.isNotBlank() && branch.isNotBlank()) { Text("save", fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun NoteSheet(vm: KeelViewModel, st: UiState) {
    var text by remember { mutableStateOf("") }
    Sheet("note", vm::closeSheet) {
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Button(onClick = { vm.submitNote(text) }, enabled = text.isNotBlank()) { Text("post note", fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun ReturnSheet(vm: KeelViewModel, st: UiState) {
    val jobId = st.sheet?.substringAfter("return:") ?: return
    var text by remember { mutableStateOf("") }
    Sheet("return job", vm::closeSheet) {
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, label = { Text("reason", fontFamily = FontFamily.Monospace) })
        Button(onClick = { vm.submitReturn(jobId, text) }, enabled = text.isNotBlank()) { Text("return", fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun ComposeSheet(vm: KeelViewModel, st: UiState) {
    var text by remember { mutableStateOf("") }
    Sheet("new teams message", vm::closeSheet) {
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, label = { Text("message", fontFamily = FontFamily.Monospace) })
        Button(onClick = { vm.submitCompose(text, null) }, enabled = text.isNotBlank()) { Text("compose", fontFamily = FontFamily.Monospace) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerModal(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                } else onDismiss()
            }) { Text("ok", fontFamily = FontFamily.Monospace) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel", fontFamily = FontFamily.Monospace) } },
    ) { DatePicker(state = state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerModal(initialMin: Int?, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    val start = initialMin ?: 540
    val state = rememberTimePickerState(initialHour = start / 60, initialMinute = start % 60, is24Hour = true)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgRaised,
        title = { Text("time", fontFamily = FontFamily.Monospace, color = Fg) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { TimePicker(state = state); ChromeTap("clear (all day)", Red, onClick = { onPick(null) }) } },
        confirmButton = { TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text("ok", fontFamily = FontFamily.Monospace) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel", fontFamily = FontFamily.Monospace) } },
    )
}

@Composable
private fun CalendarScreen(vm: KeelViewModel, st: UiState) {
    ScreenShell(
        title = "${st.selectedDate}  calendar",
        vm = vm,
        st = st,
        left = { ChromeTap("board", Cyan, onClick = vm::openBoard) },
        right = { ChromeTap("+", Green, onClick = { vm.openCalendarForm(null) }) },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ChromeTap("<", Cyan, onClick = { vm.setCalendarMonth(st.calendarMonth.minusMonths(1)) })
                Text(MonthNames[st.calendarMonth.monthValue - 1] + " " + st.calendarMonth.year, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                ChromeTap("today", Amber, onClick = {
                    val today = LocalDate.now(); vm.selectCalendarDate(today); vm.setCalendarMonth(YearMonth.from(today))
                })
                ChromeTap(">", Cyan, onClick = { vm.setCalendarMonth(st.calendarMonth.plusMonths(1)) })
            }
            MonthGrid(st, vm)
            Text("${st.selectedDate}  ${st.calendarEntries.count { it.date == st.selectedDate.toString() }} entries", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            if (st.calendarError != null) Text(st.calendarError, color = Red, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp))
            val dayEntries = st.calendarEntries.filter { it.date == st.selectedDate.toString() }
            LazyColumn(Modifier.fillMaxSize()) {
                items(dayEntries, key = { it.id }) { entry ->
                    CalendarRow(entry, vm)
                }
            }
        }
    }
}

private val MonthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

@Composable
private fun MonthGrid(st: UiState, vm: KeelViewModel) {
    val month = st.calendarMonth
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val byDate = st.calendarEntries.groupBy { it.date }
    val today = LocalDate.now()
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            for (d in listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")) {
                Text(d, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        var day = 1
        while (day <= days) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0..6) {
                    val cellIndex = day + leading - 1
                    val cellDay = if (cellIndex < days && (col >= leading || day > 1)) day else -1
                    if (cellDay > 0 && day <= days) {
                        val date = month.atDay(cellDay)
                        val entries = byDate[date.toString()].orEmpty()
                        val marker = when {
                            entries.any { it.kind == "release" } -> "◆"
                            entries.any { it.links.isNotEmpty() } -> "▪"
                            entries.isNotEmpty() -> "•"
                            else -> " "
                        }
                        val selected = date == st.selectedDate
                        Column(
                            Modifier.weight(1f).padding(1.dp)
                                .background(if (selected) Color(0xFF2A3A2A) else Color.Transparent, RoundedCornerShape(3.dp))
                                .clickable { vm.selectCalendarDate(date) }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "%2d%s".format(cellDay, marker),
                                color = when {
                                    selected -> Green
                                    date == today -> Amber
                                    date.dayOfWeek.value >= 6 -> FgDim
                                    else -> Fg
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = if (date == today || selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                        day += 1
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarRow(entry: CalendarEntry, vm: KeelViewModel) {
    Column(Modifier.fillMaxWidth().border(0.5.dp, Line).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val glyph = when (entry.kind) {
                "release" -> "◆"
                "event" -> "○"
                "milestone" -> "◇"
                "other" -> "·"
                else -> if (entry.done) "[x]" else "[ ]"
            }
            val time = entry.startMin?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "all day"
            Text(if (entry.kind == "task") "$glyph " else "$glyph ", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            Text(time, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.width(54.dp))
            Text(
                entry.title,
                color = if (entry.done) FgDim else Fg,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                textDecoration = if (entry.done) TextDecoration.LineThrough else TextDecoration.None,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (entry.body.isNotBlank()) Text(entry.body, color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            if (entry.kind == "task") ChromeTap(if (entry.done) "undo" else "done", Green, onClick = { vm.toggleCalendarDone(entry) })
            ChromeTap("edit", Cyan, onClick = { vm.openCalendarForm(entry) })
            ChromeTap("link", Cyan, onClick = { vm.openCalendarLink(entry.id) })
            ChromeTap("delete", Red, onClick = { vm.requestCalendarDelete(entry) })
        }
        for (link in entry.links) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("▪ ${link.title}  ${stateLabel(link.state)}", color = Cyan, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.weight(1f).clickable { vm.openCard(link.itemId) })
                ChromeTap("open", Cyan, onClick = { vm.openCard(link.itemId) })
                ChromeTap("unlink", Red, onClick = { vm.unlinkCalendar(entry.id, link.itemId) })
            }
        }
    }
}

@Composable
private fun CalendarFormSheet(vm: KeelViewModel, st: UiState) {
    val existing = st.formEntry
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var kind by remember(existing) { mutableStateOf(existing?.kind ?: "task") }
    var body by remember(existing) { mutableStateOf(existing?.body ?: "") }
    var meta by remember(existing) { mutableStateOf(existing?.meta?.ifBlank { "{}" } ?: "{}") }
    var date by remember(existing) { mutableStateOf(existing?.date ?: st.selectedDate.toString()) }
    var startMin by remember(existing) { mutableStateOf(existing?.startMin) }
    var endMin by remember(existing) { mutableStateOf(existing?.endMin) }
    var showDate by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Sheet(if (existing == null) "new entry" else "edit entry", vm::closeSheet) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("title", fontFamily = FontFamily.Monospace) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in listOf("task", "release", "event", "milestone", "other")) {
                    ChromeTap(k, if (kind == k) Green else FgDim, onClick = { kind = k })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChromeTap("date $date", Cyan, onClick = { showDate = true })
                ChromeTap("start ${startMin?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "all day"}", Cyan, onClick = { pickStart = true })
                ChromeTap("end ${endMin?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "-"}", Cyan, onClick = { pickEnd = true })
            }
            OutlinedTextField(body, { body = it }, label = { Text("notes", fontFamily = FontFamily.Monospace) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            OutlinedTextField(meta, { meta = it }, label = { Text("meta JSON", fontFamily = FontFamily.Monospace) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (error != null) Text(error!!, color = Red, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Button(onClick = {
                val err = validateCalendar(kind, title, body, date, startMin, endMin, meta)
                if (err != null) { error = err; return@Button }
                vm.saveCalendar(
                    CalendarDraft(
                        id = existing?.id,
                        kind = kind,
                        title = title.trim(),
                        body = body,
                        date = date,
                        startMin = startMin,
                        endMin = endMin,
                        done = existing?.done ?: false,
                        meta = meta.trim().ifEmpty { "{}" },
                    ),
                )
            }) { Text("save", fontFamily = FontFamily.Monospace) }
        }
    }
    if (showDate) DatePickerModal(
        initial = runCatching { LocalDate.parse(date) }.getOrDefault(st.selectedDate),
        onPick = { date = it.toString(); showDate = false },
        onDismiss = { showDate = false },
    )
    if (pickStart) TimePickerModal(startMin, onPick = { startMin = it; pickStart = false }, onDismiss = { pickStart = false })
    if (pickEnd) TimePickerModal(endMin, onPick = { endMin = it; pickEnd = false }, onDismiss = { pickEnd = false })
}

fun validateCalendar(kind: String, title: String, body: String, date: String, startMin: Int?, endMin: Int?, meta: String): String? {
    if (kind !in listOf("task", "release", "event", "milestone", "other")) return "unknown kind"
    if (title.trim().isEmpty() || title.trim().length > 200) return "title must be 1..200 characters"
    if (body.encodeToByteArray().size > 16 * 1024) return "notes exceed 16 KiB"
    if (runCatching { LocalDate.parse(date) }.isFailure) return "date must be YYYY-MM-DD"
    if (startMin != null && startMin !in 0..1439) return "start out of range"
    if (endMin != null) {
        if (startMin == null) return "end time requires a start time"
        if (endMin !in 0..1440 || endMin <= startMin) return "end must be after start"
    }
    val trimmed = meta.trim().ifEmpty { "{}" }
    if (trimmed.encodeToByteArray().size > 8 * 1024) return "meta exceeds 8 KiB"
    val parsed = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(trimmed) }.getOrNull()
        ?: return "meta must be JSON"
    if (parsed !is kotlinx.serialization.json.JsonObject) return "meta must be a JSON object"
    return null
}

@Composable
private fun CalendarLinkSheet(vm: KeelViewModel, st: UiState) {
    val entryId = st.linkEntryId ?: return
    var query by remember { mutableStateOf("") }
    Sheet("link a keel card", vm::closeSheet) {
        OutlinedTextField(query, { query = it }, label = { Text("filter", fontFamily = FontFamily.Monospace) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        val rowLinkIds = st.calendarEntries.firstOrNull { it.id == entryId }?.links?.map { it.itemId }?.toSet().orEmpty()
        val matches = st.board.items.filter { query.isBlank() || it.title.lowercase().contains(query.lowercase()) || it.id.contains(query) }
        LazyColumn(Modifier.height(300.dp)) {
            items(matches, key = { it.id }) { item ->
                Row(
                    Modifier.fillMaxWidth().border(0.5.dp, Line).clickable { vm.linkCalendarCard(entryId, item.id) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (rowLinkIds.contains(item.id)) "* " else "  ", color = Cyan, fontFamily = FontFamily.Monospace)
                    Text(item.title, color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stateLabel(item.state), color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: KeelViewModel, st: UiState) {
    ScreenShell(
        title = "settings",
        vm = vm,
        st = st,
        left = { ChromeTap("board", Cyan, onClick = vm::openBoard) },
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("app", color = Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("installed ${st.installedName} (${st.installedCode})", color = Fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            if (st.otaUrl.isBlank()) {
                Text("pair with an ota URL to check host APK", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            } else {
                val rel = st.hostRelease
                val line = when {
                    rel == null -> "host apk unknown · tap check"
                    !rel.available -> "host has no apk"
                    rel.versionCode > st.installedCode -> "update ${rel.versionName} (${rel.versionCode})"
                    else -> "host ${rel.versionName} (${rel.versionCode}) · up to date"
                }
                Text(line, color = if (rel != null && rel.available && rel.versionCode > st.installedCode) Amber else Fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChromeTap("check", Cyan, onClick = { vm.checkUpdate(silent = false) })
                    if (rel != null && rel.available && rel.versionCode > st.installedCode) {
                        ChromeTap("install ${rel.versionName}", Green, onClick = vm::installUpdate)
                    }
                    if (st.otaBusy) Text("downloading ${st.otaProgress}", color = Amber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
                if (st.otaError != null) Text(st.otaError!!, color = Red, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
            Text("host", color = Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("name ${st.hostName}", color = Fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Text("wire ${st.wireUrl}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            Text("ota ${st.otaUrl.ifBlank { "-" }}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            Text("daemon ${st.daemonVersion.ifBlank { "-" }} · wire v${st.hostWireVersion}", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            Text("app expects wire v7", color = FgDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChromeTap("reconnect", Cyan, onClick = vm::reconnect)
                ChromeTap("re-pair", Amber, onClick = vm::showPairing)
                ChromeTap("forget host", Red, onClick = vm::forgetHost)
            }
        }
    }
}

@Composable
fun ScanQrScreen(onResult: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val done = remember { AtomicBoolean(false) }
    val previewView = remember { PreviewView(context) }
    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val options = BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        val scanner = BarcodeScanning.getClient(options)
        val listener = Runnable {
            val provider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@Runnable
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(
                executor,
                MlKitAnalyzer(listOf(scanner), ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL, executor) { result ->
                    val barcodes = result.getValue(scanner) ?: return@MlKitAnalyzer
                    val raw = barcodes.firstOrNull()?.rawValue ?: return@MlKitAnalyzer
                    if (done.compareAndSet(false, true)) onResult(raw)
                },
            )
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure { e -> Log.w("keel-qr", "camera bind failed: ${e.javaClass.simpleName}") }
        }
        cameraProviderFuture.addListener(listener, executor)
        onDispose {
            runCatching { cameraProviderFuture.get().unbindAll() }
            scanner.close()
        }
    }
    Box(Modifier.fillMaxSize().background(Bg)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Text("scan keel pair QR", color = Green, fontFamily = FontFamily.Monospace, fontSize = 14.sp, modifier = Modifier.align(Alignment.TopCenter).padding(16.dp))
        TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) {
            Text("cancel", color = Fg, fontFamily = FontFamily.Monospace)
        }
    }
}
