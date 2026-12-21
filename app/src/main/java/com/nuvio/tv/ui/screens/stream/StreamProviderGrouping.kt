package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream

// MugiVerse: the title's "Play from" source goes first.
internal fun groupStreamsByProvider(streams: List<Stream>): List<Stream> =
    com.nuvio.tv.fenrir.MugiPlayFrom.preferFirst(groupStreamsByProviderNuvio(streams))

private fun groupStreamsByProviderNuvio(streams: List<Stream>): List<Stream> =
    streams.groupBy { stream -> stream.addonName.takeIf { stream.builtInUsenetRank == null } }
        .flatMap { (addonName, addonStreams) ->
            if (addonName == null) return@flatMap addonStreams
            addonStreams.groupBy { it.pluginSourceName?.takeIf(String::isNotBlank) ?: it.addonName }
                .entries.sortedBy { it.key.lowercase() }
                .flatMap { it.value }
        }

internal fun streamProviderHeader(stream: Stream, previous: Stream? = null): String? =
    stream.pluginSourceName?.takeIf {
        it.isNotBlank() && it != stream.addonName &&
            (previous?.addonName != stream.addonName || previous.pluginSourceName != it)
    }
