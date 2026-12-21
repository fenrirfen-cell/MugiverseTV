package com.mugiverse.community.spoiler

import com.mugiverse.community.ConfirmedProgress
import com.mugiverse.community.model.Post
import com.mugiverse.community.model.SpoilerScope

/**
 * Spoiler Shield: decides on the device whether a post may show, using only confirmed progress
 * (the app's own Cinema progress or the reader's local chapter picker). Progress never leaves
 * the device; the server only stores each post's structured boundary.
 *
 * Rules:
 *  - "none" shows; "unknown" or anything malformed stays hidden.
 *  - Unknown progress hides every bounded spoiler.
 *  - A different version (cut/edition) hides unless the post is version-agnostic.
 *  - Episode/chapter boundaries show only when confirmed progress has reached them.
 *  - "whole" (endings) shows only when the title is finished.
 */
object SpoilerShield {
    sealed interface Verdict {
        data object Show : Verdict
        data class Hide(val reason: String) : Verdict
    }

    /** The placeholder used everywhere hidden text could otherwise leak (lists, replies, previews, accessibility). */
    const val PLACEHOLDER = "Spoiler hidden"

    fun decide(scope: SpoilerScope, progress: ConfirmedProgress?, revealed: Boolean = false): Verdict {
        if (revealed) return Verdict.Show
        return when (scope.kind) {
            "none" -> Verdict.Show
            "unknown" -> Verdict.Hide("Not marked yet")
            "whole", "episode", "chapter" -> bounded(scope, progress)
            else -> Verdict.Hide("Not marked yet")
        }
    }

    private fun bounded(scope: SpoilerScope, progress: ConfirmedProgress?): Verdict {
        if (progress == null) return Verdict.Hide(label(scope))
        if (scope.version != null && progress.version != null && !scope.version.equals(progress.version, ignoreCase = true)) {
            return Verdict.Hide("Different version: ${scope.version}")
        }
        if (scope.version != null && progress.version == null && !progress.finished) return Verdict.Hide(label(scope))
        return when (scope.kind) {
            "whole" -> if (progress.finished) Verdict.Show else Verdict.Hide(label(scope))
            "episode" -> {
                val s = scope.season
                val e = scope.episode
                val ps = progress.season
                val pe = progress.episode
                when {
                    progress.finished -> Verdict.Show
                    s == null || e == null || ps == null || pe == null -> Verdict.Hide(label(scope))
                    ps > s || (ps == s && pe >= e) -> Verdict.Show
                    else -> Verdict.Hide(label(scope))
                }
            }
            "chapter" -> {
                val c = scope.chapter
                val pc = progress.chapter
                when {
                    progress.finished -> Verdict.Show
                    c == null || pc == null -> Verdict.Hide(label(scope))
                    pc >= c -> Verdict.Show
                    else -> Verdict.Hide(label(scope))
                }
            }
            else -> Verdict.Hide(label(scope))
        }
    }

    /** A short, spoiler-free description of where a post's spoilers stop. */
    fun label(scope: SpoilerScope): String = when (scope.kind) {
        "none" -> "No spoilers"
        "unknown" -> "Not marked yet"
        "whole" -> "Spoilers for the ending" + (scope.version?.let { " ($it)" } ?: "")
        "episode" -> "Spoilers up to S${scope.season ?: "?"} E${scope.episode ?: "?"}" + (scope.version?.let { " ($it)" } ?: "")
        "chapter" -> buildString {
            append("Spoilers up to ")
            scope.volume?.let { append("Vol. $it ") }
            append("Ch. ")
            append(scope.chapter?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "?")
            scope.version?.let { append(" ($it)") }
        }
        else -> "Not marked yet"
    }

    /**
     * Text safe to show outside the post itself: reply quotes, notifications, search previews and
     * screen-reader descriptions. Hidden posts only ever produce the placeholder.
     */
    fun safePreview(post: Post, progress: ConfirmedProgress?, maxChars: Int = 120): String {
        if (post.removed != null) return "Message removed"
        val body = post.body ?: return PLACEHOLDER
        return when (decide(post.spoiler, progress)) {
            is Verdict.Hide -> PLACEHOLDER
            Verdict.Show -> if (body.length <= maxChars) body else body.take(maxChars - 1) + "…"
        }
    }
}
