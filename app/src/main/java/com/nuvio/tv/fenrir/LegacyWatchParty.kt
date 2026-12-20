package com.nuvio.tv.fenrir

import com.nuvio.tv.BuildConfig

/**
 * MugiVerse TV switches off Nuvio's own Watch Party (core/party) in every build, as the phone
 * app does: it shares stream links with other people. MugiVerse's Friends module brings its own
 * Watch Together later (work plan, Phase 3).
 */
object LegacyWatchParty {
    val disabled: Boolean get() = BuildConfig.FENRIR_TV
}
