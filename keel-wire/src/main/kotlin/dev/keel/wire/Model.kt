package dev.keel.wire

const val MAGIC = "KEEL"
const val VERSION = 8
const val HEADER_LEN = 16
const val FRAME_MAX = 256 * 1024 + 32 * 1024 * 6 + 16 * 1024
const val AUTH_FRAME_MAX = 4 * 1024

const val TAG_REQUEST = 1
const val TAG_RESPONSE = 2
const val TAG_ERROR = 3
const val TAG_ADMIN = 4
const val TAG_ADMIN_RESPONSE = 5
const val TAG_AUTH = 6
const val TAG_AUTH_OK = 7

enum class TargetKind(val code: Int) { Item(0), Job(1) }

data class AuthRequest(val token: String, val client: String)
data class AuthOk(val daemonVersion: String, val wireVersion: Int, val profile: String)
data class ReplyTo(
    val kind: String,
    val chatId: String?,
    val teamId: String?,
    val channelId: String?,
    val messageId: String?,
    val senderId: String,
    val senderName: String,
    val senderKind: String,
)
data class Section(val heading: String, val body: String)
data class Point(val id: String, val text: String, val status: String)
data class Labeled(val title: String, val text: String)
data class Turn(val who: String, val text: String, val dim: Boolean)
data class Message(val id: String, val recipient: String, val text: String, val state: String, val note: String?)
data class AskOption(val label: String, val description: String, val preview: String)
data class AskPart(val header: String, val body: String, val multi: Boolean, val options: List<AskOption>)
data class Ask(val parts: List<AskPart>)
data class PlanJob(val id: String?, val parentId: String?, val title: String, val acceptance: String, val kind: String, val container: Boolean)
data class JobRow(
    val id: String,
    val title: String,
    val state: String,
    val kind: String,
    val parentId: String?,
    val container: Boolean,
    val outcome: String?,
    val failure: String?,
    val canAccept: Boolean,
    val canFix: Boolean,
    val canReturn: Boolean,
    val hasReview: Boolean,
)
data class NeedsStep(val label: String, val command: String, val check: String)
data class BoardRow(
    val id: String,
    val title: String,
    val state: String,
    val updatedAt: String,
    val project: String?,
    val latest: String?,
    val note: String?,
    val reason: String?,
    val prUrl: String?,
    val link: String?,
    val fixerPasses: Long?,
    val fixerCap: Long?,
    val opsReady: Boolean,
    val opsNote: String?,
    val needs: List<NeedsStep>,
    val diffExcerpt: String?,
    val jobs: List<JobRow>,
    val hasQuestion: Boolean,
    val paneWait: String?,
    val dropWord: String?,
    val integrateWorktree: String?,
)
data class PermitMark(
    val kind: TargetKind,
    val id: String,
    val itemId: String?,
    val permitKind: String,
    val text: String,
    val options: List<String>,
)
data class FeedbackRow(val jobId: String, val itemId: String)
data class BoardSnap(
    val items: List<BoardRow>,
    val permits: List<PermitMark>,
    val planReview: List<String>,
    val feedback: List<FeedbackRow>,
)
data class CardSnap(
    val id: String,
    val title: String,
    val state: String,
    val project: String?,
    val source: String,
    val createdAt: String,
    val updatedAt: String,
    val repo: String?,
    val targetBranch: String?,
    val kind: String,
    val link: String?,
    val dropReason: String?,
    val dropWord: String?,
    val fixer: String?,
    val prUrl: String?,
    val failures: List<Labeled>,
    val results: List<Labeled>,
    val fileNote: String?,
    val integrateWorktree: String?,
    val body: String,
    val hasPlan: Boolean,
    val summary: String,
    val sections: List<Section>,
    val openPoints: List<Point>,
    val planRev: Long,
    val planJobs: List<PlanJob>,
    val jobs: List<JobRow>,
    val ask: Ask?,
    val paneWait: String?,
    val turns: List<Turn>,
    val messages: List<Message>,
    val teamsOn: Boolean,
    val canCompose: Boolean,
    val diff: String?,
    val opsReady: Boolean,
    val opsNote: String?,
    val needs: List<NeedsStep>,
    val repoOpen: Boolean,
    val commentOpen: Boolean,
)
data class PlanSnap(
    val id: String,
    val title: String,
    val state: String,
    val summary: String,
    val rev: Long,
    val updatedAt: String,
    val sections: List<Section>,
    val jobs: List<PlanJob>,
    val openPoints: List<Point>,
)
data class ReviewSnap(
    val itemId: String,
    val jobId: String,
    val verdict: String,
    val summary: String,
    val findings: String,
    val residual: String,
    val base: String,
    val head: String,
    val stat: String,
)
data class CalendarLink(val itemId: String, val title: String, val state: String, val prUrl: String?)
data class CalendarEntry(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val date: String,
    val startMin: Int?,
    val endMin: Int?,
    val done: Boolean,
    val meta: String,
    val links: List<CalendarLink>,
)
data class CalendarDraft(
    val id: String?,
    val kind: String,
    val title: String,
    val body: String,
    val date: String,
    val startMin: Int?,
    val endMin: Int?,
    val done: Boolean,
    val meta: String,
)
data class FirmwareParam(val name: String, val value: String)
data class FirmwareProtectedRange(val start: Long, val end: Long, val label: String)
data class FirmwareImageInfo(
    val id: String,
    val name: String,
    val offset: Long,
    val size: Long,
    val sha256: String,
    val modified: String?,
)
data class FirmwareManifestSnap(
    val available: Boolean,
    val error: String?,
    val target: String,
    val profile: String,
    val tool: String,
    val layout: String,
    val availableTargets: List<String>,
    val availableLayouts: List<String>,
    val flashLimit: Long,
    val protectedRanges: List<FirmwareProtectedRange>,
    val params: List<FirmwareParam>,
    val images: List<FirmwareImageInfo>,
)
data class FirmwareChunk(
    val id: String,
    val target: String,
    val offset: Long,
    val totalSize: Long,
    val sha256: String,
    val data: ByteArray,
    val eof: Boolean,
)

sealed class Request {
    object Ping : Request()
    object Board : Request()
    data class Card(val id: String) : Request()
    data class Plan(val id: String, val rev: Long?) : Request()
    data class Review(val itemId: String, val jobId: String) : Request()
    data class Inbox(val text: String) : Request()
    data class Note(val id: String, val text: String) : Request()
    data class Approve(val id: String) : Request()
    data class Apply(val id: String) : Request()
    data class Reject(val id: String, val text: String) : Request()
    data class Drop(val id: String, val word: String) : Request()
    data class Repo(val id: String, val repo: String, val branch: String) : Request()
    data class ResolvePr(val id: String) : Request()
    data class Merge(val id: String) : Request()
    data class Accept(val itemId: String, val jobId: String) : Request()
    data class Fix(val itemId: String, val jobId: String) : Request()
    data class Return(val itemId: String, val jobId: String, val text: String) : Request()
    data class Send(val itemId: String, val messageId: String, val text: String) : Request()
    data class Discard(val itemId: String, val messageId: String) : Request()
    data class Compose(val id: String, val text: String, val to: ReplyTo?) : Request()
    data class Answer(
        val kind: TargetKind,
        val id: String,
        val picks: List<List<String>>,
        val others: List<String>,
        val notes: String,
    ) : Request()
    data class Permit(val kind: TargetKind, val id: String, val choice: String) : Request()
    data class Calendar(val from: String, val to: String) : Request()
    data class CalendarAdd(val draft: CalendarDraft) : Request()
    data class CalendarUpdate(val id: String, val draft: CalendarDraft) : Request()
    data class CalendarDelete(val id: String) : Request()
    data class CalendarDone(val id: String, val done: Boolean) : Request()
    data class CalendarLink(val entryId: String, val itemId: String) : Request()
    data class CalendarUnlink(val entryId: String, val itemId: String) : Request()
    data class RetryNeeds(val id: String) : Request()
    data class Reopen(val id: String) : Request()
    data class RetryJob(val itemId: String, val jobId: String) : Request()
    data class StartPlan(val id: String) : Request()
    data class Waive(val id: String, val pointId: String, val reason: String?) : Request()
    data class SetProject(val id: String, val project: String?) : Request()
    data class FirmwareManifest(val target: String?, val layout: String?) : Request()
    data class FirmwareImage(val target: String, val id: String, val offset: Long, val maxLen: Long) : Request()
}

sealed class Response {
    object Pong : Response()
    data class Board(val snap: BoardSnap) : Response()
    data class Card(val snap: CardSnap) : Response()
    data class Plan(val snap: PlanSnap) : Response()
    data class Review(val snap: ReviewSnap) : Response()
    data class Done(val id: String, val state: String, val detail: String) : Response()
    data class Calendar(val entries: List<CalendarEntry>) : Response()
    data class FirmwareManifest(val snap: FirmwareManifestSnap) : Response()
    data class FirmwareChunk(val chunk: dev.keel.wire.FirmwareChunk) : Response()
}

sealed class ProtoError {
    data class Decode(val message: String) : ProtoError()
    data class UnknownVersion(val version: Int) : ProtoError()
    data class UnknownTag(val tag: Int) : ProtoError()
    data class TooLarge(val len: Long) : ProtoError()
    data class Failed(val status: Int, val message: String) : ProtoError()
    object Unauthorized : ProtoError()
    fun message(): String = when (this) {
        is Decode -> "frame did not decode: $message"
        is UnknownVersion -> "frame version $version is not $VERSION"
        is UnknownTag -> "frame tag $tag is not a request"
        is TooLarge -> "frame is $len bytes"
        is Failed -> "$message (HTTP $status)"
        Unauthorized -> "unauthorized"
    }
}
