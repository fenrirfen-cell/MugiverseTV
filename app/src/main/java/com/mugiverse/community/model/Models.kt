package com.mugiverse.community.model

import kotlinx.serialization.Serializable

/** Wire models for the Community server (see community-server/src/api.ts). */

@Serializable
data class PublicProfile(val id: String, val handle: String, val avatar: String)

@Serializable
data class Versions(val terms: String, val guidelines: String, val privacy: String, val ageQuestion: String = "1")

@Serializable
data class Contact(val email: String? = null, val rulesUrl: String? = null)

@Serializable
data class CommunityConfig(
    val contact: Contact = Contact(),
    val versions: Versions,
    val avatars: List<String>,
    val reactions: List<String>,
    val stickers: List<String> = emptyList(),
    val tags: Map<String, List<String>> = emptyMap(),
    val reportCategories: List<String> = emptyList(),
    val limits: Limits = Limits(),
    val inviteOnly: Boolean = true,
    /** "normal", "conserve" (new rooms and exports pause) or "rest" (posting pauses). */
    val load: String = "normal",
    val ageAssurance: AgeAssurance = AgeAssurance(),
    /** Public Turnstile site key; null until configured on the server. */
    val turnstileSiteKey: String? = null,
    /** MugiVerse Friends: public rooms are off; only private social features. */
    val privateOnly: Boolean = true,
    /** Owner switches: a paused feature shows "paused" instead of failing. */
    val features: FeatureSwitches = FeatureSwitches(),
    val memberInvites: Int = 0,
) {
    @Serializable
    data class Limits(val postChars: Int = 2000, val noteChars: Int = 500, val appealChars: Int = 1000)
}

@Serializable
data class Challenge(val id: String, val nonce: String, val message: String, val expiresAt: Long)

@Serializable
data class Me(
    val id: String,
    val handle: String,
    val avatar: String,
    val role: String,
    val status: String,
    val statusUntil: Long? = null,
    val statusReason: String? = null,
    val needsTerms: Boolean = false,
    val versions: Versions? = null,
    val matureEligible: Boolean = false,
    val mature: MatureCheck = MatureCheck(),
    val renameAvailableAt: Long? = null,
    /** Shown only to the staff member themselves (never on public profiles). */
    val staffAlias: String? = null,
    val passkeys: Int = 0,
)

/** Age assurance per area: "declaration" (the age question; Mature adds an 18+ confirmation) or "stronger". */
@Serializable
data class AgeAssurance(val general: String = "declaration", val mature: String = "declaration")

/** What's still needed for Mature Community: "confirmation", "account_age", "restricted", "stronger_check". */
@Serializable
data class MatureCheck(
    val eligible: Boolean = false,
    val confirmed: Boolean = false,
    val missing: List<String> = emptyList(),
    val availableAt: Long? = null,
)

@Serializable
data class AuthResult(val token: String, val expiresAt: Long, val me: Me, val recoveryPhrase: String? = null)

@Serializable
data class HandleCheck(val available: Boolean, val reason: String? = null)

@Serializable
data class RoomInfo(
    val id: String,
    val kind: String,
    val area: String,
    val mediaKey: String? = null,
    val mediaType: String? = null,
    val title: String,
    val locked: Boolean = false,
    val slowModeMs: Long = 0,
    val followers: String = "<10",
    val recentlyActive: Boolean = false,
    val system: Boolean = false,
)

@Serializable
data class RoomList(val rooms: List<RoomInfo>)

/** Mirrors the server's SpoilerScope union. */
@Serializable
data class SpoilerScope(
    val kind: String,
    val version: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val volume: Int? = null,
    val chapter: Double? = null,
) {
    companion object {
        val None = SpoilerScope("none")
        val Unknown = SpoilerScope("unknown")
        fun episode(season: Int, episode: Int, version: String? = null) = SpoilerScope("episode", version, season = season, episode = episode)
        fun chapter(chapter: Double, volume: Int? = null, version: String? = null) = SpoilerScope("chapter", version, volume = volume, chapter = chapter)
        fun whole(version: String? = null) = SpoilerScope("whole", version)
    }
}

@Serializable
data class Post(
    val id: String,
    val seq: Long,
    val author: String,
    val body: String? = null,
    val replyTo: String? = null,
    val tags: List<String> = emptyList(),
    val spoiler: SpoilerScope = SpoilerScope.None,
    val sticker: String? = null,
    val createdAt: Long,
    val reactions: Map<String, Int> = emptyMap(),
    val mine: List<String> = emptyList(),
    val removed: String? = null,
    val pendingReview: Boolean = false,
    val card: TitleCard? = null,
)

@Serializable
data class PostPage(val posts: List<Post>, val authors: List<PublicProfile>, val censored: Boolean = false)

@Serializable
data class NewPost(
    val body: String,
    val replyTo: String? = null,
    val tags: List<String> = emptyList(),
    val spoiler: SpoilerScope? = null,
    val sticker: String? = null,
    val card: TitleCard? = null,
)

@Serializable
data class ReportRequest(
    val category: String,
    val roomId: String? = null,
    val postId: String? = null,
    val targetPublicId: String? = null,
    val note: String? = null,
    /** Other messages the reporter picked (up to 9). */
    val extra: List<String> = emptyList(),
    /** A run of messages, only when the reporter explicitly authorized it. */
    val snapshot: ReportSnapshot? = null,
)

@Serializable
data class MyAction(
    val id: String,
    val kind: String,
    val reason: String,
    val rule: String? = null,
    val at: Long,
    val until: Long? = null,
    val reversed: Boolean = false,
    val appeal: String? = null,
)

@Serializable
data class ApiErrorBody(val error: ApiErrorInfo)

@Serializable
data class ApiErrorInfo(
    val code: String,
    val message: String,
    val until: Long? = null,
    val retryAfterMs: Long? = null,
    val readyAt: Long? = null,
    val missing: List<String> = emptyList(),
    val level: String? = null,
    /** Blocked message: where the slur is in the sender's own text (start, end), so it can be highlighted. */
    val spans: List<List<Int>> = emptyList(),
    val feature: String? = null,
)

// ---------------------------------------------------------------- moderation

@Serializable
data class ModOverview(
    val pendingReports: Int,
    val urgentReports: Int,
    val activeMembers: Int,
    val suspended: Int,
    val banned: Int,
    val openAppeals: Int,
    val emergency: Boolean,
)

@Serializable
data class ReportSummary(
    val id: String,
    val category: String,
    val urgent: Boolean,
    val createdAt: Long,
    val roomId: String? = null,
    val postId: String? = null,
    val status: String,
    val target: PublicProfile? = null,
)

@Serializable
data class LadderSuggestion(val strikes: Int, val action: String, val durationMs: Long? = null)

@Serializable
data class ReportDetail(
    val id: String,
    val category: String,
    val urgent: Boolean,
    val createdAt: Long,
    val status: String,
    val roomId: String? = null,
    val postId: String? = null,
    val excerpt: String? = null,
    val note: String? = null,
    val resolution: String? = null,
    /** Messages the reporter chose to send, exactly as they saw them. */
    val evidence: List<EvidenceItem> = emptyList(),
    val evidenceAuthors: List<PublicProfile> = emptyList(),
    /** False if stored evidence was changed after the report (null when there is none). */
    val evidenceIntact: Boolean? = null,
    val target: PublicProfile? = null,
    val targetActiveStrikes: Int = 0,
    val targetOtherReports: Int = 0,
    val suggestion: LadderSuggestion? = null,
)

@Serializable
data class Decision(
    val decision: String,
    val rule: String? = null,
    val reason: String? = null,
    val severity: String = "ordinary",
    val confirm: Boolean = false,
    val durationMs: Long? = null,
)

@Serializable
data class MemberSummary(val id: String, val handle: String, val avatar: String, val status: String)

@Serializable
data class HistoryEntry(
    val id: String,
    val kind: String,
    val reason: String,
    val rule: String? = null,
    val at: Long,
    val until: Long? = null,
    val reversed: Boolean = false,
)

@Serializable
data class MemberDetail(
    val id: String,
    val handle: String,
    val avatar: String,
    val status: String,
    val statusUntil: Long? = null,
    val role: String,
    val joined: Long,
    val activeStrikes: Int,
    val suggestion: LadderSuggestion,
    val history: List<HistoryEntry>,
    val invite: InviteSummary? = null,
    /** Hate Speech & Discrimination flags (automatic and member reports) in the last 90 days. */
    /** True when the request was sent to the owner (staff accounts are reviewed by the owner). */
    val escalated: Boolean = false,
)

@Serializable
data class InviteSummary(val id: String, val othersJoined: Int = 0, val othersRestricted: Int = 0)

@Serializable
data class AppealItem(val id: String, val text: String, val at: Long, val action: AppealAction, val member: PublicProfile)

@Serializable
data class AppealAction(val kind: String, val reason: String, val rule: String? = null, val at: Long)

@Serializable
data class FilterTerms(val block: List<String> = emptyList(), val review: List<String> = emptyList())

@Serializable
data class AuditEntry(
    val seq: Long,
    val at: Long,
    val actor: String,
    val action: String,
    val target: String? = null,
    val reason: String? = null,
    val detail: String? = null,
)

@Serializable
data class AuditVerification(val ok: Boolean, val through: Long, val done: Boolean, val problem: String? = null)

@Serializable
data class Status(val ok: Boolean, val paused: Boolean, val load: String = "normal", val inviteOnly: Boolean = true)

// ---------------------------------------------------------------- staff security

/** Options for a passkey ceremony; [publicKey] is the standard WebAuthn JSON for Credential Manager. */
@Serializable
data class PasskeyOptions(val challengeId: String, val publicKey: kotlinx.serialization.json.JsonObject)

@Serializable
data class PasskeyInfo(val id: String, val label: String, val createdAt: Long, val lastUsedAt: Long? = null, val synced: Boolean = false)

@Serializable
data class Elevation(val elevatedUntil: Long, val freshUntil: Long)

@Serializable
data class ClaimResult(val me: Me, val ownerRecoveryCode: String)

@Serializable
data class RecoveryStatus(val pending: Boolean, val readyAt: Long? = null)

@Serializable
data class RecoveryStarted(val readyAt: Long)

@Serializable
data class RoleResult(val enrollmentCode: String? = null, val staffAlias: String? = null)

@Serializable
data class StaffMember(val id: String, val handle: String, val role: String, val alias: String? = null, val passkeys: Int = 0)

// ---------------------------------------------------------------- staff inbox

@Serializable
data class InboxItem(val id: String, val kind: String, val title: String, val count: Int = 1, val at: Long, val read: Boolean = false)

@Serializable
data class NotifyPrefs(
    val urgent: Boolean = true,
    val reports: Boolean = true,
    val appeals: Boolean = true,
    val security: Boolean = true,
    val escalations: Boolean = true,
)

@Serializable
data class Inbox(val unread: Int, val items: List<InboxItem>, val prefs: NotifyPrefs = NotifyPrefs())

// ---------------------------------------------------------------- invites, holds, infrastructure

@Serializable
data class InviteCreated(val id: String, val code: String, val uses: Int, val expiresAt: Long)

@Serializable
data class InviteInfo(val id: String, val by: String, val createdAt: Long, val expiresAt: Long, val usesLeft: Int, val revoked: Boolean, val joined: Int)

@Serializable
data class HoldInfo(val id: String, val member: String? = null, val reason: String, val createdAt: Long, val until: Long)

@Serializable
data class UsageMetric(val name: String, val label: String, val used: Long, val limit: Long, val percent: Double)

@Serializable
data class LoadInfo(val level: String, val ratio: Double)

@Serializable
data class Infrastructure(
    val day: String,
    val resetsAt: String,
    val metrics: List<UsageMetric>,
    val liveConnections: Int = 0,
    val errorsToday: Int = 0,
    val load: LoadInfo,
    val emergency: Boolean = false,
    val override: String? = null,
    val lastCleanup: Long? = null,
    val notes: List<String> = emptyList(),
)

// ---------------------------------------------------------------- Watch Party

/** A private party. Only public catalog ids and public profiles; never sources, URLs or files. */
@Serializable
data class PartyInfo(
    val id: String,
    val roomId: String,
    val area: String = "general",
    val mediaKey: String,
    val mediaType: String,
    val title: String,
    val host: String? = null,
    val members: List<String> = emptyList(),
    val profiles: List<PublicProfile> = emptyList(),
    val locked: Boolean = false,
    val maxMembers: Int = 8,
    val youAreHost: Boolean = false,
    val scheduledAt: Long? = null,
    val invited: List<PublicProfile> = emptyList(),
)

@Serializable
data class PartyEpisode(val season: Int, val episode: Int)

@Serializable
data class ReadyCheck(val id: Int, val startedAt: Long, val ready: List<String> = emptyList(), val notReady: List<String> = emptyList())

/** Server-authoritative playback state. While [playing], the position advances from [at] (server clock). */
@Serializable
data class PartyState(
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val at: Long = 0,
    val rate: Float = 1f,
    val seq: Long = 0,
    val by: String? = null,
    val episode: PartyEpisode? = null,
    val readyCheck: ReadyCheck? = null,
    val everyoneControls: Boolean = false,
    val host: String = "",
    val hostAway: Boolean = false,
    val ended: Boolean = false,
)

/** Others see a status and a rounded "behind by" only, never exact positions. */
@Serializable
data class PartyPresence(
    val id: String,
    val status: String,
    val behindS: Int = 0,
    /** Compared with the host's video length on the server: "same", "different" or "unknown". */
    val version: String = "unknown",
    /** The quality of the video ("1080p"), when known. */
    val quality: String? = null,
)

@Serializable
data class PartyCreated(val party: PartyInfo, val code: String)

@Serializable
data class PartyJoined(val party: PartyInfo)
