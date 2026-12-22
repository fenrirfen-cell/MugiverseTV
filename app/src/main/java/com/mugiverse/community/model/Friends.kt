package com.mugiverse.community.model

import kotlinx.serialization.Serializable

// MugiVerse Friends: what the server returns for friends, private chats, Story Rooms, Reading
// Together, shared titles and Watch Party invitations. Usernames and preset avatars only.

@Serializable
data class Friend(
    val id: String,
    val handle: String,
    val avatar: String,
    val since: Long = 0,
    /** Only when this friend chose to show it, and only as "active recently". */
    val activeRecently: Boolean = false,
    /** Only what this friend shares with you (their Privacy settings). */
    val watching: SharedTitle? = null,
    val lately: List<SharedTitle> = emptyList(),
)

/** A public catalog title a friend shares; never the source. */
@Serializable
data class SharedTitle(val mediaKey: String, val mediaType: String, val title: String)

/** One privacy setting: "nobody", "chosen" or "friends". */
@Serializable
data class PrivacyWho(val who: String = "nobody", val chosen: List<String> = emptyList()) {
    fun allows(friendId: String?): Boolean = who == "friends" || (who == "chosen" && friendId != null && friendId in chosen)
}

@Serializable
data class PrivacySettings(
    val active: Boolean = false,
    val watching: PrivacyWho = PrivacyWho(),
    val lately: PrivacyWho = PrivacyWho(),
    val invites: PrivacyWho = PrivacyWho("friends"),
)

@Serializable
data class WatchingShared(val shared: Boolean = false)

@Serializable
data class FriendRequestIn(val id: String, val from: PublicProfile? = null, val at: Long = 0)

@Serializable
data class FriendRequestOut(val id: String, val to: PublicProfile? = null, val at: Long = 0)

@Serializable
data class FriendsOverview(
    /** Your own friend code ("XXXXX-XXXXX-XXXXX"); shown only to you. QR content: "MUGIFRIEND:<code>". */
    val code: String,
    val showActivity: Boolean = false,
    val friends: List<Friend> = emptyList(),
    val incoming: List<FriendRequestIn> = emptyList(),
    val outgoing: List<FriendRequestOut> = emptyList(),
)

@Serializable
data class FriendLookup(val profile: PublicProfile, val alreadyFriends: Boolean = false, val pending: Boolean = false)

@Serializable
data class FriendStatus(val status: String)

@Serializable
data class SocialUnread(val requests: Int = 0, val chats: Int = 0)

/**
 * Any story: a catalog title or an original work (web novels with no catalog entry). Metadata
 * only: never links, files or sources. Artwork is looked up by each app from public catalogs;
 * originals get a placeholder cover.
 */
@Serializable
data class StoryIdentity(
    val format: String,
    val title: String,
    val author: String? = null,
    val year: Int? = null,
    val mediaKey: String? = null,
)

@Serializable
data class ReadingGoal(val unit: String, val target: Int, val dueAt: Long? = null)

@Serializable
data class ConversationMember(
    val id: String,
    val handle: String = "member",
    val avatar: String = "avatar_01",
    val role: String = "member",
    /** Shared reading progress (only for members who chose to share it). */
    val progress: Int? = null,
    /** Ready-check answer; null when there's no ready check. */
    val ready: Boolean? = null,
)

@Serializable
data class ConversationInfo(
    val id: String,
    /** "dm", "group", "story" or "reading". */
    val kind: String,
    val title: String? = null,
    val story: StoryIdentity? = null,
    val goal: ReadingGoal? = null,
    val spoilerMode: String = "tagged",
    val myRole: String = "member",
    val muted: Boolean = false,
    val lastActivity: Long = 0,
    val unread: Boolean = false,
    val members: List<ConversationMember> = emptyList(),
    val readyCheck: Boolean = false,
    val pins: List<String> = emptyList(),
    /** Story Rooms: deletion notice after 11 months without messages, and when it would happen. */
    val deletionNoticeAt: Long? = null,
    val deletesAt: Long? = null,
) {
    val isAdmin: Boolean get() = myRole == "owner" || myRole == "admin"
}

@Serializable
data class ConversationSummary(
    val id: String,
    val kind: String,
    val title: String? = null,
    val story: StoryIdentity? = null,
    val with: List<PublicProfile> = emptyList(),
    val lastActivity: Long = 0,
    val unread: Boolean = false,
    val muted: Boolean = false,
    val myRole: String = "member",
    /** The owner paused this kind of chat for now. */
    val paused: Boolean = false,
)

@Serializable
data class NewConversation(
    val kind: String,
    val with: String? = null,
    val title: String? = null,
    val story: StoryIdentity? = null,
    val members: List<String> = emptyList(),
    val goal: ReadingGoal? = null,
    val spoilerMode: String? = null,
)

/** A shared or recommended title (or several) inside a message. */
@Serializable
data class TitleCard(
    val kind: String,
    val titles: List<StoryIdentity> = emptyList(),
    /** kind "extensions": a friend's extension list, packed by their app (only their app and yours can read it). */
    val pack: String? = null,
    /** kind "party": an invitation to the sender's Watch Party; the server fills in the title and the time. */
    val partyId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val scheduledAt: Long? = null,
    /** kind "screen": a screen share in this chat; [minutes] once it's over. */
    val shareId: String? = null,
    val sound: Boolean = false,
    val minutes: Int? = null,
)

/** A screen share that is on right now. */
@Serializable
data class ShareNow(val id: String, val by: String, val sound: Boolean = false, val startedAt: Long = 0)

@Serializable
data class ShareNowAnswer(val share: ShareNow? = null)

@Serializable
data class PartyInvitation(
    val partyId: String,
    val title: String,
    val mediaKey: String,
    val mediaType: String,
    val scheduledAt: Long? = null,
    val invitedAt: Long = 0,
    val host: PublicProfile? = null,
)

/** One message as a report would carry it (exactly what the reporter saw). */
@Serializable
data class EvidenceItem(
    val id: String,
    val seq: Long = 0,
    val author: String,
    val at: Long = 0,
    val text: String? = null,
    val sticker: String? = null,
    val replyTo: String? = null,
    val removed: String? = null,
    val reported: Boolean = false,
)

@Serializable
data class EvidencePreview(val evidence: List<EvidenceItem> = emptyList(), val authors: List<PublicProfile> = emptyList())

@Serializable
data class ReportSnapshot(val from: String, val to: String, val authorized: Boolean)

@Serializable
data class FeatureSwitches(
    val registration: Boolean = true,
    val messages: Boolean = true,
    val groups: Boolean = true,
    val storyRooms: Boolean = true,
    val watchParty: Boolean = true,
    val readingTogether: Boolean = true,
    val all: Boolean = true,
)
