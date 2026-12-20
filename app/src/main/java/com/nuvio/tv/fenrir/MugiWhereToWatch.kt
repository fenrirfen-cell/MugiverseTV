package com.nuvio.tv.fenrir

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.Meta
import org.json.JSONObject
import java.util.Locale

/**
 * MugiVerse (from the phone app): "Where to watch" on the title page, the official streaming,
 * rent and buy services in your country from TMDB's watch providers, with the JustWatch credit
 * TMDB requires. Shows nothing when TMDB has no data. Hook: one call under Nuvio's hero action row.
 */
object MugiWhereToWatch {

    data class Provider(val name: String, val logo: String?)
    data class Offers(val region: String, val stream: List<Provider>, val rent: List<Provider>, val buy: List<Provider>) {
        val isEmpty get() = stream.isEmpty() && rent.isEmpty() && buy.isEmpty()
    }

    fun region(): String = Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase() ?: "US"

    suspend fun load(meta: Meta): Offers? = runCatching {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return null
        val isMovie = meta.rawType == "movie"
        val id = MugiTmdb.id(meta.id, meta.imdbId, isMovie) ?: return null
        val region = region()
        val r = JSONObject(MugiTmdb.get("${if (isMovie) "movie" else "tv"}/$id/watch/providers"))
            .optJSONObject("results")?.optJSONObject(region) ?: return null
        fun list(key: String) = r.optJSONArray(key)?.let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Provider(o.optString("provider_name"), o.optString("logo_path").takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w92$it" })
            }
        }.orEmpty()
        val stream = list("flatrate") + list("free") + list("ads")
        Offers(region, stream.distinctBy { it.name }, list("rent"), list("buy")).takeUnless { it.isEmpty }
    }.getOrNull()

    @Composable
    fun Section(meta: Meta) {
        var offers by remember(meta.id) { mutableStateOf<Offers?>(null) }
        LaunchedEffect(meta.id) { offers = load(meta) }
        val o = offers ?: return
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        Column(Modifier.padding(top = 10.dp)) {
            Text(
                (if (spanish) "Dónde verla" else "Where to watch") + " (${o.region})",
                fontSize = 13.sp,
                color = Color(0xFFA7A7B2),
            )
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Group(if (spanish) "Streaming" else "Stream", o.stream)
                Group(if (spanish) "Alquiler" else "Rent", o.rent.filterNot { r -> o.stream.any { it.name == r.name } })
                Group(if (spanish) "Compra" else "Buy", o.buy.filterNot { b -> o.rent.any { it.name == b.name } })
            }
            Spacer(Modifier.height(4.dp))
            // Required credit for TMDB's watch provider data.
            Text(
                if (spanish) "Datos de streaming de JustWatch" else "Streaming data from JustWatch",
                fontSize = 10.sp,
                color = Color(0xFF8A8A95),
            )
        }
    }

    @Composable
    private fun Group(label: String, providers: List<Provider>) {
        if (providers.isEmpty()) return
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            providers.take(5).forEach { p ->
                if (p.logo != null) {
                    AsyncImage(
                        model = p.logo,
                        contentDescription = p.name,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)),
                    )
                    Spacer(Modifier.width(4.dp))
                }
            }
            Spacer(Modifier.width(2.dp))
            Text(label, fontSize = 12.sp, color = Color.White)
        }
    }
}
