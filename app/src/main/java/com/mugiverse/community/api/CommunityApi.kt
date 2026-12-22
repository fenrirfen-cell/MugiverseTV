package com.mugiverse.community.api

import com.mugiverse.community.model.*
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A server refusal with its stable code and a message safe to show. */
class CommunityException(
    val status: Int,
    val code: String,
    override val message: String,
    val until: Long? = null,
    val retryAfterMs: Long? = null,
    val readyAt: Long? = null,
    val missing: List<String> = emptyList(),
    val level: String? = null,
    val spans: List<List<Int>> = emptyList(),
    val feature: String? = null,
) : Exception(message) {
    /** The message wasn't sent because it includes a slur (only the sender is told). */
    val blockedHate: Boolean get() = code == "blocked_hate"
    val featurePaused: Boolean get() = code == "feature_paused"
    /**
     * Cloudflare's free daily limit was reached (or the server is otherwise unavailable): show
     * "Community is resting". A "conserve" refusal only pauses that one feature, not all of Community.
     */
    val resting: Boolean get() = status == 429 && code == "quota" || status == 502 || status == 503 && code != "paused" && code != "feature_paused" && level != "conserve" || status == 0
    val paused: Boolean get() = code == "paused"
    val signedOut: Boolean get() = status == 401 && code == "signed_out"
}

private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

@Serializable private data class Ok(val ok: Boolean = true)

/** Linked devices: a TV signed in to this account (never the key itself). */
@Serializable data class LinkedDevice(val id: String, val label: String, val createdAt: Long, val lastSeenAt: Long, val current: Boolean = false)
@Serializable data class LinkedDevices(val devices: List<LinkedDevice>, val thisDevice: String? = null)
@Serializable data class LinkPreview(val label: String)
@Serializable data class LinkApproved(val label: String, val devices: List<LinkedDevice>)
/** "Send my extensions" to your own TV: the pack waiting for this TV (the TV only). */
@Serializable data class DeviceInbox(val pack: String? = null, val sentAt: Long? = null)
@Serializable data class LinkStart(val linkId: String, val code: String, val expiresAt: Long)
@Serializable data class LinkState(val status: String)
@Serializable private data class ActionList(val actions: List<MyAction>)
@Serializable private data class ReportList(val reports: List<ReportSummary>)
@Serializable private data class MemberList(val members: List<MemberSummary>)
@Serializable private data class AppealList(val appeals: List<AppealItem>)
@Serializable private data class AuditList(val entries: List<AuditEntry>)
@Serializable private data class Created(val id: String)
@Serializable private data class PartyList(val parties: List<PartyInfo>)
@Serializable private data class HostResult(val code: String? = null)
@Serializable private data class PasskeyList(val passkeys: List<PasskeyInfo>)
@Serializable private data class InviteList(val invites: List<InviteInfo>)
@Serializable private data class HoldList(val holds: List<HoldInfo>)
@Serializable private data class StaffList(val staff: List<StaffMember>)
@Serializable private data class TagMap(val tags: Map<String, List<String>>)
@Serializable private data class PrefsResult(val prefs: NotifyPrefs)
@Serializable private data class RecoveryCode(val ownerRecoveryCode: String)
@Serializable private data class Relations(val hidden: List<PublicProfile>, val blocked: List<String> = emptyList())
@Serializable data class Filters(val general: FilterTerms, val mature: FilterTerms)
@Serializable private data class ConversationList(val conversations: List<ConversationSummary>)
@Serializable private data class Pins(val pins: List<String>)
@Serializable private data class PartyStatus(val id: String, val state: String)
@Serializable private data class PartyStatuses(val parties: List<PartyStatus>)
@Serializable private data class Invitations(val invitations: List<PartyInvitation>)
@Serializable private data class FeaturesResult(val features: FeatureSwitches)
@Serializable private data class MemberInvitesResult(val memberInvites: Int)
@Serializable private data class Deleted(val ok: Boolean = true, val deleted: Boolean = false)
@Serializable private data class Presence(val showActivity: Boolean)
@Serializable private data class FriendCodeResult(val code: String)

class CommunityApi(baseUrl: String, private val http: HttpClient) {
    private val base = baseUrl.trimEnd('/')
    var token: String? = null

    private suspend fun <T> call(method: HttpMethod, path: String, body: JsonObject? = null, out: KSerializer<T>): T {
        val response = try {
            http.request("$base$path") {
                this.method = method
                token?.let { header("Authorization", "Bearer $it") }
                if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(body.toString())
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // a cancelled request (e.g. the name check restarting as you type) is not "offline" (owner Dec 18:
            // typing a Friends name switched the whole screen to "Community can't be reached right now")
            throw e
        } catch (e: Exception) {
            throw CommunityException(0, "offline", "Community can't be reached right now.")
        }
        val text = response.bodyAsText()
        val status = response.status.value
        if (status !in 200..299) {
            val info = runCatching { json.decodeFromString(ApiErrorBody.serializer(), text).error }.getOrNull()
            // Cloudflare's own over-limit page (error 1027) is not our JSON: treat as resting.
            val code = info?.code ?: if (status == 429 || status == 503) "quota" else "server"
            throw CommunityException(
                if (info == null && status == 503) 429 else status, code, info?.message ?: "Community is resting. Please try again later.",
                info?.until, info?.retryAfterMs, info?.readyAt, info?.missing ?: emptyList(), info?.level,
                info?.spans ?: emptyList(), info?.feature,
            )
        }
        return json.decodeFromString(out, text)
    }

    private fun obj(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject(build)
    private inline fun <reified T> enc(value: T): JsonObject = json.encodeToJsonElement(kotlinx.serialization.serializer<T>(), value) as JsonObject
    private fun seg(value: String) = value.encodeURLPathPart()

    // -------------------------------------------------------------- friends (private; checked on the server)

    suspend fun friends(): FriendsOverview = call(HttpMethod.Get, "/v1/friends", out = FriendsOverview.serializer())
    suspend fun rotateFriendCode(): String = call(HttpMethod.Post, "/v1/friends/code", obj {}, FriendCodeResult.serializer()).code
    suspend fun lookupFriend(code: String): FriendLookup = call(HttpMethod.Post, "/v1/friends/lookup", obj { put("code", code) }, FriendLookup.serializer())
    suspend fun sendFriendRequest(code: String): String = call(HttpMethod.Post, "/v1/friends/requests", obj { put("code", code) }, FriendStatus.serializer()).status
    suspend fun answerFriendRequest(id: String, accept: Boolean): String =
        call(HttpMethod.Post, "/v1/friends/requests/${seg(id)}/${if (accept) "accept" else "decline"}", obj {}, FriendStatus.serializer()).status
    suspend fun cancelFriendRequest(id: String) { call(HttpMethod.Delete, "/v1/friends/requests/${seg(id)}", out = Ok.serializer()) }
    suspend fun removeFriend(publicId: String) { call(HttpMethod.Delete, "/v1/friends/${seg(publicId)}", out = Ok.serializer()) }
    /** Who can see what you watch, and who can invite you. */
    suspend fun privacy(): com.mugiverse.community.model.PrivacySettings = call(HttpMethod.Get, "/v1/me/privacy", out = com.mugiverse.community.model.PrivacySettings.serializer())
    suspend fun setPrivacy(what: String, who: String, chosen: List<String>? = null): com.mugiverse.community.model.PrivacySettings =
        call(HttpMethod.Put, "/v1/me/privacy", obj {
            put("what", what); put("who", who)
            if (chosen != null) put("chosen", kotlinx.serialization.json.JsonArray(chosen.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }, com.mugiverse.community.model.PrivacySettings.serializer())
    /** What's on, for the friends you share it with; the answer says whether anyone may see it. */
    suspend fun setWatching(mediaKey: String, mediaType: String, title: String): Boolean =
        call(HttpMethod.Put, "/v1/me/watching", obj { put("mediaKey", mediaKey); put("mediaType", mediaType); put("title", title) }, com.mugiverse.community.model.WatchingShared.serializer()).shared
    suspend fun stopWatching() { call(HttpMethod.Put, "/v1/me/watching", obj { put("stop", true) }, com.mugiverse.community.model.WatchingShared.serializer()) }
    suspend fun setPresence(visible: Boolean): Boolean = call(HttpMethod.Put, "/v1/me/presence", obj { put("visible", visible) }, Presence.serializer()).showActivity
    // Linked devices (TVs). The phone confirms a TV's code; the TV then signs in with its own key.
    suspend fun previewLink(code: String): LinkPreview = call(HttpMethod.Post, "/v1/link/preview", obj { put("code", code) }, LinkPreview.serializer())
    suspend fun approveLink(code: String): LinkApproved = call(HttpMethod.Post, "/v1/link/approve", obj { put("code", code) }, LinkApproved.serializer())
    suspend fun devices(): LinkedDevices = call(HttpMethod.Get, "/v1/devices", out = LinkedDevices.serializer())
    suspend fun unlinkDevice(id: String) { call(HttpMethod.Delete, "/v1/devices/${seg(id)}", out = Ok.serializer()) }
    /** Phone: leaves this phone's packed extension list for one of its TVs (a newer one replaces a waiting one). */
    suspend fun sendExtensionsToDevice(id: String, pack: String) {
        call(HttpMethod.Post, "/v1/devices/${seg(id)}/extensions", obj { put("pack", pack) }, Ok.serializer())
    }
    /** TV: the pack its phone left for it, if any. */
    suspend fun deviceInbox(): DeviceInbox = call(HttpMethod.Get, "/v1/devices/inbox", out = DeviceInbox.serializer())
    /** TV: took (or declined) the waiting pack. */
    suspend fun clearDeviceInbox() { call(HttpMethod.Delete, "/v1/devices/inbox", out = Ok.serializer()) }
    suspend fun startLink(challengeId: String, deviceKey: String, signature: String, label: String): LinkStart =
        call(HttpMethod.Post, "/v1/link/start", obj { put("challengeId", challengeId); put("deviceKey", deviceKey); put("signature", signature); put("label", label) }, LinkStart.serializer())
    suspend fun linkStatus(linkId: String): LinkState = call(HttpMethod.Get, "/v1/link/status?id=${seg(linkId)}", out = LinkState.serializer())

    suspend fun unread(): SocialUnread = call(HttpMethod.Get, "/v1/unread", out = SocialUnread.serializer())

    // -------------------------------------------------------------- private conversations

    suspend fun conversations(): List<ConversationSummary> = call(HttpMethod.Get, "/v1/conversations", out = ConversationList.serializer()).conversations
    suspend fun createConversation(request: NewConversation): ConversationInfo = call(HttpMethod.Post, "/v1/conversations", enc(request), ConversationInfo.serializer())
    suspend fun conversation(id: String): ConversationInfo = call(HttpMethod.Get, "/v1/conversations/${seg(id)}", out = ConversationInfo.serializer())
    suspend fun updateConversation(id: String, body: JsonObject): ConversationInfo = call(HttpMethod.Patch, "/v1/conversations/${seg(id)}", body, ConversationInfo.serializer())
    suspend fun leaveConversation(id: String): Boolean = call(HttpMethod.Post, "/v1/conversations/${seg(id)}/leave", obj {}, Deleted.serializer()).deleted
    suspend fun deleteConversation(id: String) { call(HttpMethod.Delete, "/v1/conversations/${seg(id)}", out = Deleted.serializer()) }
    suspend fun addMembers(id: String, members: List<String>): ConversationInfo =
        call(HttpMethod.Post, "/v1/conversations/${seg(id)}/members", obj { put("members", kotlinx.serialization.json.JsonArray(members.map { kotlinx.serialization.json.JsonPrimitive(it) })) }, ConversationInfo.serializer())
    suspend fun removeMember(id: String, publicId: String): ConversationInfo = call(HttpMethod.Delete, "/v1/conversations/${seg(id)}/members/${seg(publicId)}", out = ConversationInfo.serializer())
    suspend fun setMemberRole(id: String, publicId: String, role: String): ConversationInfo =
        call(HttpMethod.Put, "/v1/conversations/${seg(id)}/members/${seg(publicId)}/role", obj { put("role", role) }, ConversationInfo.serializer())
    suspend fun markRead(id: String) { call(HttpMethod.Put, "/v1/conversations/${seg(id)}/read", obj {}, Ok.serializer()) }
    suspend fun muteConversation(id: String, on: Boolean) { call(HttpMethod.Put, "/v1/conversations/${seg(id)}/mute", obj { put("on", on) }, Ok.serializer()) }
    suspend fun pin(id: String, postId: String, on: Boolean): List<String> =
        call(if (on) HttpMethod.Put else HttpMethod.Delete, "/v1/conversations/${seg(id)}/pins/${seg(postId)}", if (on) obj {} else null, Pins.serializer()).pins
    suspend fun setReading(id: String, body: JsonObject): ConversationInfo = call(HttpMethod.Put, "/v1/conversations/${seg(id)}/reading", body, ConversationInfo.serializer())
    suspend fun readingControl(id: String, action: String): ConversationInfo = call(HttpMethod.Post, "/v1/conversations/${seg(id)}/reading", obj { put("action", action) }, ConversationInfo.serializer())
    suspend fun postsById(roomId: String, ids: List<String>): PostPage =
        call(HttpMethod.Get, "/v1/rooms/${seg(roomId)}/posts?ids=${ids.joinToString(",") { it.encodeURLParameter() }}", out = PostPage.serializer())
    suspend fun reportPreview(request: ReportRequest): EvidencePreview = call(HttpMethod.Post, "/v1/reports/preview", enc(request), EvidencePreview.serializer())

    // -------------------------------------------------------------- Watch Party invitations

    /** Where invitation cards stand for you: "invited", "joined", "ended" or "closed". */
    suspend fun partyStatuses(ids: List<String>): Map<String, String> =
        call(HttpMethod.Get, "/v1/parties/status?ids=${ids.joinToString(",") { it.encodeURLParameter() }}", out = PartyStatuses.serializer()).parties.associate { it.id to it.state }
    /** The screen share that's on in this chat, or null. */
    suspend fun shareNow(roomId: String): com.mugiverse.community.model.ShareNow? =
        call(HttpMethod.Get, "/v1/rooms/${seg(roomId)}/share", out = com.mugiverse.community.model.ShareNowAnswer.serializer()).share
    suspend fun partyInvitations(): List<PartyInvitation> = call(HttpMethod.Get, "/v1/parties/invitations", out = Invitations.serializer()).invitations
    suspend fun inviteToParty(partyId: String, members: List<String>): PartyInfo =
        call(HttpMethod.Post, "/v1/parties/${seg(partyId)}/invite", obj { put("members", kotlinx.serialization.json.JsonArray(members.map { kotlinx.serialization.json.JsonPrimitive(it) })) }, PartyJoined.serializer()).party
    suspend fun acceptPartyInvite(partyId: String): PartyInfo = call(HttpMethod.Post, "/v1/parties/${seg(partyId)}/accept", obj {}, PartyJoined.serializer()).party
    suspend fun declinePartyInvite(partyId: String) { call(HttpMethod.Post, "/v1/parties/${seg(partyId)}/decline", obj {}, Ok.serializer()) }

    // -------------------------------------------------------------- owner switches

    suspend fun setFeatures(changes: Map<String, Boolean>): FeatureSwitches =
        call(HttpMethod.Put, "/v1/mod/features", obj { changes.forEach { (k, v) -> put(k, v) } }, FeaturesResult.serializer()).features
    suspend fun setMemberInvites(count: Int): Int = call(HttpMethod.Put, "/v1/mod/member-invites", obj { put("count", count) }, MemberInvitesResult.serializer()).memberInvites

    // -------------------------------------------------------------- public
    suspend fun status(): Status = call(HttpMethod.Get, "/v1/status", out = Status.serializer())
    suspend fun config(): CommunityConfig = call(HttpMethod.Get, "/v1/config", out = CommunityConfig.serializer())
    suspend fun challenge(purpose: String): Challenge = call(HttpMethod.Post, "/v1/auth/challenge", obj { put("purpose", purpose) }, Challenge.serializer())
    suspend fun handleAvailable(handle: String): HandleCheck =
        call(HttpMethod.Get, "/v1/handles/available?handle=${handle.encodeURLParameter()}", out = HandleCheck.serializer())

    suspend fun register(
        challengeId: String, deviceKey: String, signature: String, handle: String, avatar: String,
        birthYear: Int, birthMonth: Int, accepted: Versions, turnstile: String, invite: String?,
    ): AuthResult = call(HttpMethod.Post, "/v1/auth/register", obj {
        put("challengeId", challengeId); put("deviceKey", deviceKey); put("signature", signature)
        put("handle", handle); put("avatar", avatar); put("birthYear", birthYear); put("birthMonth", birthMonth)
        put("accepted", enc(accepted)); put("turnstile", turnstile); invite?.let { put("invite", it) }
    }, AuthResult.serializer())

    suspend fun login(challengeId: String, deviceKey: String, signature: String): AuthResult =
        call(HttpMethod.Post, "/v1/auth/login", obj { put("challengeId", challengeId); put("deviceKey", deviceKey); put("signature", signature) }, AuthResult.serializer())

    suspend fun recover(challengeId: String, deviceKey: String, signature: String, phrase: String, turnstile: String): AuthResult =
        call(HttpMethod.Post, "/v1/auth/recover", obj {
            put("challengeId", challengeId); put("deviceKey", deviceKey); put("signature", signature); put("phrase", phrase); put("turnstile", turnstile)
        }, AuthResult.serializer())

    // -------------------------------------------------------------- account
    suspend fun logout() { call(HttpMethod.Post, "/v1/auth/logout", obj {}, Ok.serializer()) }
    suspend fun revokeAll() { call(HttpMethod.Post, "/v1/auth/revoke-all", obj {}, Ok.serializer()) }
    suspend fun me(): Me = call(HttpMethod.Get, "/v1/me", out = Me.serializer())
    suspend fun rename(handle: String): Me = call(HttpMethod.Patch, "/v1/me", obj { put("handle", handle) }, Me.serializer())
    suspend fun setAvatar(avatar: String): Me = call(HttpMethod.Patch, "/v1/me", obj { put("avatar", avatar) }, Me.serializer())
    suspend fun acceptTerms(versions: Versions): Me = call(HttpMethod.Post, "/v1/me/terms", obj { put("accepted", enc(versions)) }, Me.serializer())
    suspend fun deleteAccount() { call(HttpMethod.Delete, "/v1/me", out = Ok.serializer()) }
    /** Separate 18+ confirmation for Mature Community (both boxes must be ticked). */
    suspend fun confirmMature(): Me = call(HttpMethod.Post, "/v1/me/mature", obj { put("adult", true); put("understood", true) }, Me.serializer())
    suspend fun leaveMature(): Me = call(HttpMethod.Delete, "/v1/me/mature", out = Me.serializer())
    /** The member's own data as JSON text (saved by the app wherever the member chooses). */
    suspend fun exportData(): String = call(HttpMethod.Get, "/v1/me/export", out = JsonObject.serializer()).toString()
    suspend fun myActions(): List<MyAction> = call(HttpMethod.Get, "/v1/me/actions", out = ActionList.serializer()).actions
    suspend fun appeal(actionId: String, text: String) {
        call(HttpMethod.Post, "/v1/appeals", obj { put("actionId", actionId); put("text", text) }, Ok.serializer())
    }

    // -------------------------------------------------------------- rooms
    suspend fun rooms(kind: String? = null, query: String? = null, area: String? = null): List<RoomInfo> {
        val params = listOfNotNull(
            kind?.let { "kind=${it.encodeURLParameter()}" },
            query?.takeIf { it.isNotBlank() }?.let { "q=${it.encodeURLParameter()}" },
            area?.let { "area=${it.encodeURLParameter()}" },
        )
        return call(HttpMethod.Get, "/v1/rooms" + if (params.isEmpty()) "" else "?" + params.joinToString("&"), out = RoomList.serializer()).rooms
    }
    suspend fun myRooms(): List<RoomInfo> = call(HttpMethod.Get, "/v1/rooms/mine", out = RoomList.serializer()).rooms
    suspend fun room(id: String): RoomInfo = call(HttpMethod.Get, "/v1/rooms/${seg(id)}", out = RoomInfo.serializer())
    suspend fun storyRoom(mediaKey: String, mediaType: String, title: String): RoomInfo =
        call(HttpMethod.Post, "/v1/rooms/story", obj { put("mediaKey", mediaKey); put("mediaType", mediaType); put("title", title) }, RoomInfo.serializer())
    suspend fun follow(roomId: String, on: Boolean) {
        call(if (on) HttpMethod.Put else HttpMethod.Delete, "/v1/rooms/${seg(roomId)}/follow", out = Ok.serializer())
    }
    suspend fun posts(roomId: String, before: Long? = null, after: Long? = null, limit: Int = 50): PostPage {
        val params = listOfNotNull(before?.let { "before=$it" }, after?.let { "after=$it" }, "limit=$limit").joinToString("&")
        return call(HttpMethod.Get, "/v1/rooms/${seg(roomId)}/posts?$params", out = PostPage.serializer())
    }
    suspend fun post(roomId: String, post: NewPost): PostPage = call(HttpMethod.Post, "/v1/rooms/${seg(roomId)}/posts", enc(post), PostPage.serializer())
    suspend fun react(roomId: String, postId: String, reaction: String, on: Boolean): Post =
        call(if (on) HttpMethod.Put else HttpMethod.Delete, "/v1/rooms/${seg(roomId)}/posts/${seg(postId)}/reactions/${seg(reaction)}", out = Post.serializer())
    suspend fun deletePost(roomId: String, postId: String) {
        call(HttpMethod.Delete, "/v1/rooms/${seg(roomId)}/posts/${seg(postId)}", out = Ok.serializer())
    }

    // -------------------------------------------------------------- safety
    suspend fun report(request: ReportRequest): String = call(HttpMethod.Post, "/v1/reports", enc(request), Created.serializer()).id
    suspend fun setRelation(publicId: String, kind: String, on: Boolean) {
        call(if (on) HttpMethod.Put else HttpMethod.Delete, "/v1/relations/${seg(publicId)}/${seg(kind)}", out = Ok.serializer())
    }
    suspend fun hiddenMembers(): List<PublicProfile> = call(HttpMethod.Get, "/v1/relations", out = Relations.serializer()).hidden

    // -------------------------------------------------------------- Watch Party (private, invite-only)
    /** Starts a party for a public catalog title. The returned code is shown once. */
    suspend fun createParty(
        mediaKey: String, mediaType: String, title: String, area: String, episode: PartyEpisode?,
        invite: List<String> = emptyList(), scheduledAt: Long? = null,
    ): PartyCreated =
        call(HttpMethod.Post, "/v1/parties", obj {
            put("mediaKey", mediaKey); put("mediaType", mediaType); put("title", title); put("area", area)
            episode?.let { put("season", it.season); put("episode", it.episode) }
            if (invite.isNotEmpty()) put("invite", kotlinx.serialization.json.JsonArray(invite.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            scheduledAt?.let { put("scheduledAt", it) }
        }, PartyCreated.serializer())
    suspend fun joinParty(code: String): PartyInfo = call(HttpMethod.Post, "/v1/parties/join", obj { put("code", code) }, PartyJoined.serializer()).party
    suspend fun myParties(): List<PartyInfo> = call(HttpMethod.Get, "/v1/parties", out = PartyList.serializer()).parties
    suspend fun party(id: String): PartyInfo = call(HttpMethod.Get, "/v1/parties/${seg(id)}", out = PartyJoined.serializer()).party
    suspend fun leaveParty(id: String) { call(HttpMethod.Post, "/v1/parties/${seg(id)}/leave", obj {}, Ok.serializer()) }
    /** Host: "lock", "unlock", "kick", "transfer", "new_code" or "end". Returns the new code for "new_code". */
    suspend fun partyHost(id: String, action: String, publicId: String? = null): String? =
        call(HttpMethod.Post, "/v1/parties/${seg(id)}/host", obj { put("action", action); publicId?.let { put("publicId", it) } }, HostResult.serializer()).code
    suspend fun endPartyAsStaff(id: String, reason: String) {
        call(HttpMethod.Post, "/v1/mod/parties/${seg(id)}/end", obj { put("reason", reason) }, Ok.serializer())
    }

    // -------------------------------------------------------------- staff security (passkeys verified by the server)
    suspend fun passkeyOptions(purpose: String, code: String? = null): PasskeyOptions =
        call(HttpMethod.Post, "/v1/staff/passkey/options", obj { put("purpose", purpose); code?.let { put("code", it) } }, PasskeyOptions.serializer())
    private fun credential(responseJson: String): JsonObject = json.parseToJsonElement(responseJson) as JsonObject
    suspend fun claimOwner(code: String, challengeId: String, responseJson: String): ClaimResult =
        call(HttpMethod.Post, "/v1/owner/claim", obj { put("code", code); put("challengeId", challengeId); put("credential", credential(responseJson)) }, ClaimResult.serializer())
    suspend fun enrollModerator(code: String, challengeId: String, responseJson: String) {
        call(HttpMethod.Post, "/v1/staff/enroll", obj { put("code", code); put("challengeId", challengeId); put("credential", credential(responseJson)) }, Ok.serializer())
    }
    suspend fun passkeys(): List<PasskeyInfo> = call(HttpMethod.Get, "/v1/staff/passkeys", out = PasskeyList.serializer()).passkeys
    suspend fun addPasskey(challengeId: String, responseJson: String, label: String): List<PasskeyInfo> =
        call(HttpMethod.Post, "/v1/staff/passkeys", obj { put("challengeId", challengeId); put("credential", credential(responseJson)); put("label", label) }, PasskeyList.serializer()).passkeys
    suspend fun removePasskey(id: String): List<PasskeyInfo> = call(HttpMethod.Delete, "/v1/staff/passkeys/${seg(id)}", out = PasskeyList.serializer()).passkeys
    suspend fun stepUp(challengeId: String, responseJson: String): Elevation =
        call(HttpMethod.Post, "/v1/mod/step-up", obj { put("challengeId", challengeId); put("credential", credential(responseJson)) }, Elevation.serializer())
    suspend fun inbox(): Inbox = call(HttpMethod.Get, "/v1/staff/inbox", out = Inbox.serializer())
    suspend fun markInboxRead() { call(HttpMethod.Post, "/v1/staff/inbox/read", obj {}, Ok.serializer()) }
    suspend fun setNotifyPrefs(prefs: NotifyPrefs): NotifyPrefs = call(HttpMethod.Put, "/v1/staff/inbox/prefs", enc(prefs), PrefsResult.serializer()).prefs
    suspend fun startOwnerRecovery(code: String): RecoveryStarted = call(HttpMethod.Post, "/v1/owner/recovery", obj { put("code", code) }, RecoveryStarted.serializer())
    suspend fun ownerRecoveryStatus(): RecoveryStatus = call(HttpMethod.Get, "/v1/owner/recovery", out = RecoveryStatus.serializer())
    suspend fun completeOwnerRecovery(challengeId: String, responseJson: String): ClaimResult =
        call(HttpMethod.Post, "/v1/owner/recovery/complete", obj { put("challengeId", challengeId); put("credential", credential(responseJson)) }, ClaimResult.serializer())
    suspend fun cancelOwnerRecovery() { call(HttpMethod.Delete, "/v1/owner/recovery", out = Ok.serializer()) }
    suspend fun newOwnerRecoveryCode(): String = call(HttpMethod.Post, "/v1/owner/recovery-code", obj {}, RecoveryCode.serializer()).ownerRecoveryCode

    // -------------------------------------------------------------- moderation center
    suspend fun overview(): ModOverview = call(HttpMethod.Get, "/v1/mod/overview", out = ModOverview.serializer())
    suspend fun reports(status: String = "open"): List<ReportSummary> = call(HttpMethod.Get, "/v1/mod/reports?status=$status", out = ReportList.serializer()).reports
    suspend fun report(id: String): ReportDetail = call(HttpMethod.Get, "/v1/mod/reports/${seg(id)}", out = ReportDetail.serializer())
    suspend fun decide(reportId: String, decision: Decision) {
        call(HttpMethod.Post, "/v1/mod/reports/${seg(reportId)}/decision", enc(decision), Ok.serializer())
    }
    suspend fun members(query: String): List<MemberSummary> =
        call(HttpMethod.Get, "/v1/mod/members?q=${query.encodeURLParameter()}", out = MemberList.serializer()).members
    suspend fun member(publicId: String): MemberDetail = call(HttpMethod.Get, "/v1/mod/members/${seg(publicId)}", out = MemberDetail.serializer())
    suspend fun actOnMember(publicId: String, action: String, reason: String, confirm: Boolean, durationMs: Long? = null): MemberDetail =
        call(HttpMethod.Post, "/v1/mod/members/${seg(publicId)}/action", obj {
            put("action", action); put("reason", reason); put("confirm", confirm); durationMs?.let { put("durationMs", it) }
        }, MemberDetail.serializer())
    suspend fun setRole(publicId: String, role: String): RoleResult =
        call(HttpMethod.Put, "/v1/mod/members/${seg(publicId)}/role", obj { put("role", role) }, RoleResult.serializer())
    suspend fun resetModeratorPasskeys(publicId: String): RoleResult = call(HttpMethod.Delete, "/v1/mod/members/${seg(publicId)}/passkeys", out = RoleResult.serializer())
    suspend fun staff(): List<StaffMember> = call(HttpMethod.Get, "/v1/mod/staff", out = StaffList.serializer()).staff
    suspend fun invites(): List<InviteInfo> = call(HttpMethod.Get, "/v1/mod/invites", out = InviteList.serializer()).invites
    suspend fun createInvite(uses: Int, days: Int): InviteCreated =
        call(HttpMethod.Post, "/v1/mod/invites", obj { put("uses", uses); put("days", days); put("adultInApprovedLocation", true) }, InviteCreated.serializer())
    suspend fun revokeInvite(id: String) { call(HttpMethod.Delete, "/v1/mod/invites/${seg(id)}", out = Ok.serializer()) }
    suspend fun tags(): Map<String, List<String>> = call(HttpMethod.Get, "/v1/mod/tags", out = TagMap.serializer()).tags
    suspend fun setTags(kind: String, tags: List<String>): Map<String, List<String>> =
        call(HttpMethod.Put, "/v1/mod/tags/${seg(kind)}", obj { put("tags", kotlinx.serialization.json.JsonArray(tags.map { kotlinx.serialization.json.JsonPrimitive(it) })) }, TagMap.serializer()).tags
    suspend fun holds(): List<HoldInfo> = call(HttpMethod.Get, "/v1/mod/holds", out = HoldList.serializer()).holds
    suspend fun placeHold(publicId: String, reason: String, days: Int) {
        call(HttpMethod.Post, "/v1/mod/members/${seg(publicId)}/hold", obj { put("reason", reason); put("days", days) }, Ok.serializer())
    }
    suspend fun releaseHold(id: String) { call(HttpMethod.Delete, "/v1/mod/holds/${seg(id)}", out = Ok.serializer()) }
    /** Owner: the owner's prohibited terms, allow-list and the number of built-in terms. */
    suspend fun hateTerms(): JsonObject = call(HttpMethod.Get, "/v1/mod/hate-terms", out = JsonObject.serializer())
    suspend fun setHateTerms(custom: kotlinx.serialization.json.JsonArray, allow: List<String>): JsonObject =
        call(HttpMethod.Put, "/v1/mod/hate-terms", obj { put("custom", custom); put("allow", kotlinx.serialization.json.JsonArray(allow.map { kotlinx.serialization.json.JsonPrimitive(it) })) }, JsonObject.serializer())
    suspend fun testHate(text: String): JsonObject = call(HttpMethod.Post, "/v1/mod/hate-terms/test", obj { put("text", text) }, JsonObject.serializer())
    suspend fun infrastructure(): Infrastructure = call(HttpMethod.Get, "/v1/mod/infrastructure", out = Infrastructure.serializer())
    /** null = automatic; "conserve" or "rest" = rest early. */
    suspend fun setCapacity(mode: String?) { call(HttpMethod.Put, "/v1/mod/capacity", obj { mode?.let { put("mode", it) } }, Ok.serializer()) }
    suspend fun setAgeAssurance(general: String, mature: String): AgeAssurance =
        call(HttpMethod.Put, "/v1/mod/age-assurance", obj { put("general", general); put("mature", mature) }, AgeAssurance.serializer())
    suspend fun appeals(): List<AppealItem> = call(HttpMethod.Get, "/v1/mod/appeals", out = AppealList.serializer()).appeals
    suspend fun decideAppeal(id: String, reverse: Boolean, note: String?) {
        call(HttpMethod.Post, "/v1/mod/appeals/${seg(id)}/decision", obj { put("decision", if (reverse) "reverse" else "uphold"); note?.let { put("note", it) } }, Ok.serializer())
    }
    suspend fun filters(): Filters = call(HttpMethod.Get, "/v1/mod/filters", out = Filters.serializer())
    suspend fun setFilters(area: String, terms: FilterTerms) { call(HttpMethod.Put, "/v1/mod/filters/${seg(area)}", enc(terms), Ok.serializer()) }
    suspend fun roomControls(roomId: String, locked: Boolean?, slowModeMs: Long?): RoomInfo =
        call(HttpMethod.Put, "/v1/mod/rooms/${seg(roomId)}", obj { locked?.let { put("locked", it) }; slowModeMs?.let { put("slowModeMs", it) } }, RoomInfo.serializer())
    suspend fun approvePost(roomId: String, postId: String) { call(HttpMethod.Post, "/v1/mod/rooms/${seg(roomId)}/posts/${seg(postId)}/approve", obj {}, Ok.serializer()) }
    suspend fun removePost(roomId: String, postId: String, reason: String) {
        call(HttpMethod.Post, "/v1/mod/rooms/${seg(roomId)}/posts/${seg(postId)}/remove", obj { put("reason", reason) }, Ok.serializer())
    }
    suspend fun emergency(on: Boolean) { call(HttpMethod.Post, "/v1/mod/emergency", obj { put("on", on); put("confirm", true) }, Ok.serializer()) }
    suspend fun audit(target: String? = null): List<AuditEntry> =
        call(HttpMethod.Get, "/v1/mod/audit" + (target?.let { "?target=${it.encodeURLParameter()}" } ?: ""), out = AuditList.serializer()).entries
    suspend fun verifyAudit(from: Long, limit: Int = 300): AuditVerification =
        call(HttpMethod.Get, "/v1/mod/audit/verify?from=$from&limit=$limit", out = AuditVerification.serializer())
}

