package dev.keel.wire

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

data class Header(val version: Int, val tag: Int, val corr: Long, val len: Long)

fun writeFrame(out: OutputStream, tag: Int, corr: Long, payload: ByteArray) {
    if (payload.size > FRAME_MAX) throw IllegalArgumentException("frame too large")
    val header = ByteArray(HEADER_LEN)
    MAGIC.encodeToByteArray().copyInto(header, 0)
    header[4] = VERSION.toByte()
    header[5] = tag.toByte()
    header[8] = (corr and 0xff).toByte()
    header[9] = ((corr ushr 8) and 0xff).toByte()
    header[10] = ((corr ushr 16) and 0xff).toByte()
    header[11] = ((corr ushr 24) and 0xff).toByte()
    val len = payload.size
    header[12] = (len and 0xff).toByte()
    header[13] = ((len ushr 8) and 0xff).toByte()
    header[14] = ((len ushr 16) and 0xff).toByte()
    header[15] = ((len ushr 24) and 0xff).toByte()
    out.write(header)
    out.write(payload)
    out.flush()
}

class WireException(val kind: Kind, message: String, val hostVersion: Int? = null) : Exception(message) {
    enum class Kind { BadMagic, UnknownVersion, TooLarge, Io, Decode }
}

fun parseHeader(bytes: ByteArray): Header {
    if (bytes.size != HEADER_LEN) throw WireException(WireException.Kind.Decode, "short header")
    if (String(bytes, 0, 4, Charsets.US_ASCII) != MAGIC) {
        throw WireException(WireException.Kind.BadMagic, "bad magic")
    }
    val version = bytes[4].toInt() and 0xff
    if (version != VERSION) {
        throw WireException(
            WireException.Kind.UnknownVersion,
            "frame version $version is not $VERSION",
            version,
        )
    }
    val len = (bytes[12].toLong() and 0xff) or
        ((bytes[13].toLong() and 0xff) shl 8) or
        ((bytes[14].toLong() and 0xff) shl 16) or
        ((bytes[15].toLong() and 0xff) shl 24)
    if (len > FRAME_MAX) throw WireException(WireException.Kind.TooLarge, "frame is $len bytes")
    val corr = (bytes[8].toLong() and 0xff) or
        ((bytes[9].toLong() and 0xff) shl 8) or
        ((bytes[10].toLong() and 0xff) shl 16) or
        ((bytes[11].toLong() and 0xff) shl 24)
    return Header(version, bytes[5].toInt() and 0xff, corr, len)
}

private fun readFully(input: InputStream, size: Int): ByteArray {
    val out = ByteArray(size)
    var off = 0
    while (off < size) {
        val n = input.read(out, off, size - off)
        if (n <= 0) throw EOFException("eof")
        off += n
    }
    return out
}

fun readFrame(input: InputStream, maxLen: Long = FRAME_MAX.toLong()): Pair<Header, ByteArray> {
    val header = parseHeader(readFully(input, HEADER_LEN))
    if (header.len > maxLen) throw WireException(WireException.Kind.TooLarge, "frame is ${header.len} bytes")
    val payload = if (header.len == 0L) ByteArray(0) else readFully(input, header.len.toInt())
    return header to payload
}

fun encodeAuthRequest(req: AuthRequest): ByteArray = PostcardWriter().apply {
    string(req.token); string(req.client)
}.toByteArray()

fun decodeAuthOk(bytes: ByteArray): AuthOk {
    val r = PostcardReader(bytes)
    return AuthOk(r.string(), r.u16(), r.string())
}

fun encodeRequest(req: Request): ByteArray {
    val w = PostcardWriter()
    when (req) {
        Request.Ping -> w.u8(0)
        Request.Board -> w.u8(1)
        is Request.Card -> { w.u8(2); w.string(req.id) }
        is Request.Plan -> { w.u8(3); w.string(req.id); w.optU32(req.rev) }
        is Request.Review -> { w.u8(4); w.string(req.itemId); w.string(req.jobId) }
        is Request.Inbox -> { w.u8(5); w.string(req.text) }
        is Request.Note -> { w.u8(6); w.string(req.id); w.string(req.text) }
        is Request.Approve -> { w.u8(7); w.string(req.id) }
        is Request.Apply -> { w.u8(8); w.string(req.id) }
        is Request.Reject -> { w.u8(9); w.string(req.id); w.string(req.text) }
        is Request.Drop -> { w.u8(10); w.string(req.id); w.string(req.word) }
        is Request.Repo -> { w.u8(11); w.string(req.id); w.string(req.repo); w.string(req.branch) }
        is Request.ResolvePr -> { w.u8(12); w.string(req.id) }
        is Request.Merge -> { w.u8(13); w.string(req.id) }
        is Request.Accept -> { w.u8(14); w.string(req.itemId); w.string(req.jobId) }
        is Request.Fix -> { w.u8(15); w.string(req.itemId); w.string(req.jobId) }
        is Request.Return -> { w.u8(16); w.string(req.itemId); w.string(req.jobId); w.string(req.text) }
        is Request.Send -> { w.u8(17); w.string(req.itemId); w.string(req.messageId); w.string(req.text) }
        is Request.Discard -> { w.u8(18); w.string(req.itemId); w.string(req.messageId) }
        is Request.Compose -> {
            w.u8(19); w.string(req.id); w.string(req.text)
            if (req.to == null) w.u8(0) else {
                w.u8(1)
                val t = req.to
                w.string(t.kind); w.optString(t.chatId); w.optString(t.teamId)
                w.optString(t.channelId); w.optString(t.messageId)
                w.string(t.senderId); w.string(t.senderName); w.string(t.senderKind)
            }
        }
        is Request.Answer -> {
            w.u8(20); w.u8(req.kind.code); w.string(req.id)
            w.list(req.picks) { group -> w.list(group) { item -> w.string(item) } }
            w.list(req.others) { item -> w.string(item) }
            w.string(req.notes)
        }
        is Request.Permit -> { w.u8(21); w.u8(req.kind.code); w.string(req.id); w.string(req.choice) }
        is Request.Calendar -> { w.u8(22); w.string(req.from); w.string(req.to) }
        is Request.CalendarAdd -> { w.u8(23); writeDraft(w, req.draft) }
        is Request.CalendarUpdate -> { w.u8(24); w.string(req.id); writeDraft(w, req.draft) }
        is Request.CalendarDelete -> { w.u8(25); w.string(req.id) }
        is Request.CalendarDone -> { w.u8(26); w.string(req.id); w.bool(req.done) }
        is Request.CalendarLink -> { w.u8(27); w.string(req.entryId); w.string(req.itemId) }
        is Request.CalendarUnlink -> { w.u8(28); w.string(req.entryId); w.string(req.itemId) }
        is Request.RetryNeeds -> { w.u8(29); w.string(req.id) }
        is Request.Reopen -> { w.u8(30); w.string(req.id) }
        is Request.RetryJob -> { w.u8(31); w.string(req.itemId); w.string(req.jobId) }
        is Request.StartPlan -> { w.u8(32); w.string(req.id) }
        is Request.Waive -> { w.u8(33); w.string(req.id); w.string(req.pointId); w.optString(req.reason) }
        is Request.SetProject -> { w.u8(34); w.string(req.id); w.optString(req.project) }
        is Request.FirmwareManifest -> { w.u8(35); w.optString(req.target); w.optString(req.layout) }
        is Request.FirmwareImage -> { w.u8(36); w.string(req.target); w.string(req.id); w.u64(req.offset); w.u32(req.maxLen) }
    }
    return w.toByteArray()
}

private fun writeDraft(w: PostcardWriter, d: CalendarDraft) {
    w.optString(d.id); w.string(d.kind); w.string(d.title); w.string(d.body); w.string(d.date)
    w.optU16(d.startMin); w.optU16(d.endMin); w.bool(d.done); w.string(d.meta)
}

fun decodeResponse(bytes: ByteArray): Response {
    val r = PostcardReader(bytes)
    val variant = r.u8()
    return when (variant) {
        0 -> Response.Pong
        1 -> Response.Board(readBoardSnap(r))
        2 -> Response.Card(readCardSnap(r))
        3 -> Response.Plan(readPlanSnap(r))
        4 -> Response.Review(readReviewSnap(r))
        5 -> Response.Done(r.string(), r.string(), r.string())
        6 -> Response.Calendar(r.list { readCalendarEntry(r) })
        7 -> Response.FirmwareManifest(readFirmwareManifest(r))
        8 -> Response.FirmwareChunk(readFirmwareChunk(r))
        else -> throw IllegalArgumentException("unknown response variant $variant")
    }
}

fun decodeError(bytes: ByteArray): ProtoError {
    val r = PostcardReader(bytes)
    return when (val variant = r.u8()) {
        0 -> ProtoError.Decode(r.string())
        1 -> ProtoError.UnknownVersion(r.u8())
        2 -> ProtoError.UnknownTag(r.u8())
        3 -> ProtoError.TooLarge(r.u32())
        4 -> ProtoError.Failed(r.u16(), r.string())
        5 -> ProtoError.Unauthorized
        else -> throw IllegalArgumentException("unknown error variant $variant")
    }
}

private fun readSection(r: PostcardReader) = Section(r.string(), r.string())
private fun readPoint(r: PostcardReader) = Point(r.string(), r.string(), r.string())
private fun readLabeled(r: PostcardReader) = Labeled(r.string(), r.string())
private fun readTurn(r: PostcardReader) = Turn(r.string(), r.string(), r.bool())
private fun readMessage(r: PostcardReader) = Message(r.string(), r.string(), r.string(), r.string(), r.optString())
private fun readAsk(r: PostcardReader) = Ask(r.list {
    AskPart(r.string(), r.string(), r.bool(), r.list { AskOption(r.string(), r.string(), r.string()) })
})
private fun readPlanJob(r: PostcardReader) = PlanJob(r.optString(), r.optString(), r.string(), r.string(), r.string(), r.bool())
private fun readJobRow(r: PostcardReader) = JobRow(
    r.string(), r.string(), r.string(), r.string(), r.optString(), r.bool(), r.optString(), r.optString(),
    r.bool(), r.bool(), r.bool(), r.bool(),
)
private fun readNeeds(r: PostcardReader) = NeedsStep(r.string(), r.string(), r.string())
private fun readBoardRow(r: PostcardReader) = BoardRow(
    id = r.string(), title = r.string(), state = r.string(), updatedAt = r.string(),
    project = r.optString(), latest = r.optString(), note = r.optString(), reason = r.optString(),
    prUrl = r.optString(), link = r.optString(), fixerPasses = r.optI64(), fixerCap = r.optI64(),
    opsReady = r.bool(), opsNote = r.optString(), needs = r.list { readNeeds(r) },
    diffExcerpt = r.optString(), jobs = r.list { readJobRow(r) },
    hasQuestion = r.bool(), paneWait = r.optString(), dropWord = r.optString(), integrateWorktree = r.optString(),
)
private fun readBoardSnap(r: PostcardReader) = BoardSnap(
    items = r.list { readBoardRow(r) },
    permits = r.list {
        val kind = if (r.u8() == 0) TargetKind.Item else TargetKind.Job
        PermitMark(kind, r.string(), r.optString(), r.string(), r.string(), r.list { r.string() })
    },
    planReview = r.list { r.string() },
    feedback = r.list { FeedbackRow(r.string(), r.string()) },
)
private fun readCardSnap(r: PostcardReader) = CardSnap(
    id = r.string(), title = r.string(), state = r.string(), project = r.optString(), source = r.string(),
    createdAt = r.string(), updatedAt = r.string(), repo = r.optString(), targetBranch = r.optString(),
    kind = r.string(), link = r.optString(), dropReason = r.optString(), dropWord = r.optString(),
    fixer = r.optString(), prUrl = r.optString(), failures = r.list { readLabeled(r) },
    results = r.list { readLabeled(r) }, fileNote = r.optString(), integrateWorktree = r.optString(),
    body = r.string(), hasPlan = r.bool(), summary = r.string(), sections = r.list { readSection(r) },
    openPoints = r.list { readPoint(r) }, planRev = r.i64(), planJobs = r.list { readPlanJob(r) },
    jobs = r.list { readJobRow(r) }, ask = if (r.u8() == 1) readAsk(r) else null,
    paneWait = r.optString(), turns = r.list { readTurn(r) }, messages = r.list { readMessage(r) },
    teamsOn = r.bool(), canCompose = r.bool(), diff = r.optString(), opsReady = r.bool(),
    opsNote = r.optString(), needs = r.list { readNeeds(r) }, repoOpen = r.bool(), commentOpen = r.bool(),
)
private fun readPlanSnap(r: PostcardReader) = PlanSnap(
    r.string(), r.string(), r.string(), r.string(), r.i64(), r.string(),
    r.list { readSection(r) }, r.list { readPlanJob(r) }, r.list { readPoint(r) },
)
private fun readReviewSnap(r: PostcardReader) = ReviewSnap(
    r.string(), r.string(), r.string(), r.string(), r.string(), r.string(), r.string(), r.string(), r.string(),
)
private fun readCalendarEntry(r: PostcardReader) = CalendarEntry(
    id = r.string(), kind = r.string(), title = r.string(), body = r.string(), date = r.string(),
    startMin = r.optU16(), endMin = r.optU16(), done = r.bool(), meta = r.string(),
    links = r.list { CalendarLink(r.string(), r.string(), r.string(), r.optString()) },
)

private fun readFirmwareManifest(r: PostcardReader): FirmwareManifestSnap = FirmwareManifestSnap(
    available = r.bool(),
    error = r.optString(),
    target = r.string(),
    profile = r.string(),
    tool = r.string(),
    layout = r.string(),
    availableTargets = r.list { r.string() },
    availableLayouts = r.list { r.string() },
    flashLimit = r.u64(),
    protectedRanges = r.list { FirmwareProtectedRange(r.u64(), r.u64(), r.string()) },
    params = r.list { FirmwareParam(r.string(), r.string()) },
    images = r.list {
        FirmwareImageInfo(r.string(), r.string(), r.u64(), r.u64(), r.string(), r.optString())
    },
)
private fun readFirmwareChunk(r: PostcardReader): FirmwareChunk = FirmwareChunk(
    id = r.string(),
    target = r.string(),
    offset = r.u64(),
    totalSize = r.u64(),
    sha256 = r.string(),
    data = r.bytes(),
    eof = r.bool(),
)
