package com.nuvio.tv.updater

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.GitHubReleaseApi
import com.nuvio.tv.updater.model.AppUpdate
import javax.inject.Inject
import javax.inject.Singleton

internal class NoEligibleUpdateException(channel: UpdateChannel) :
    IllegalStateException("No compatible APK release found for ${channel.storedValue} channel")

@Singleton
class UpdateRepository @Inject constructor(
    private val gitHubReleaseApi: GitHubReleaseApi
) {

    suspend fun getLatestUpdate(channel: UpdateChannel): Result<AppUpdate> {
        return runCatching {
            val owner = BuildConfig.GITHUB_OWNER
            val repo = BuildConfig.GITHUB_REPO

            // MugiVerse Home never updates itself: every release here belongs to one of the other apps.
            if (BuildConfig.MUGIVERSE_LAUNCHER) throw NoEligibleUpdateException(channel)

            // MugiVerse TV: its builds are published as "mugiversetv-..." releases (older ones as
            // "fenrirtv-...") next to the phone app's; take the newest of those, whatever the channel.
            if (BuildConfig.FENRIR_TV) {
                val response = gitHubReleaseApi.getReleases(owner = owner, repo = repo)
                if (!response.isSuccessful) error("GitHub API error: ${response.code()}")
                // Test builds follow the newest test build; everyone else only ever sees real releases.
                val own = response.body().orEmpty().filter { !it.draft }.let { all ->
                    if (BuildConfig.MUGIVERSE_TEST) all.mapNotNull { r -> MugiTestBuilds.number(r.tagName)?.let { n -> n to r } }.sortedByDescending { it.first }.map { it.second }
                    else all.filter { com.nuvio.tv.fenrir.SpanishApp.isOwnRelease(it.tagName.orEmpty()) }
                }
                val (dto, asset) = own
                    .firstNotNullOfOrNull { release ->
                        val assets = if (BuildConfig.MUGIVERSE_TEST) release.assets.filter { MugiTestBuilds.isOwnFile(it.name, BuildConfig.MUGIVERSE_SPANISH) } else release.assets
                        AbiSelector.chooseBestApkAsset(assets)?.let { release to it }
                    }
                    ?: throw NoEligibleUpdateException(channel)
                val tag = dto.tagName.orEmpty()
                return@runCatching AppUpdate(
                    tag = tag,
                    title = dto.name?.takeIf { it.isNotBlank() } ?: tag,
                    notes = dto.body.orEmpty(),
                    releaseUrl = dto.htmlUrl,
                    assetName = asset.name,
                    assetUrl = asset.browserDownloadUrl,
                    assetSizeBytes = asset.size
                )
            }

            val releases = when (channel) {
                UpdateChannel.STABLE -> {
                    val response = gitHubReleaseApi.getLatestRelease(owner = owner, repo = repo)
                    if (!response.isSuccessful) {
                        error("GitHub API error: ${response.code()}")
                    }
                    listOf(response.body() ?: error("Empty GitHub release response"))
                }
                UpdateChannel.BETA -> {
                    val response = gitHubReleaseApi.getReleases(owner = owner, repo = repo)
                    if (!response.isSuccessful) {
                        error("GitHub API error: ${response.code()}")
                    }
                    response.body() ?: error("Empty GitHub release response")
                }
            }
            val releaseWithAsset = ReleaseSelector
                .eligibleReleases(releases, channel)
                .firstNotNullOfOrNull { release ->
                    AbiSelector.chooseBestApkAsset(release.assets)?.let { asset ->
                        release to asset
                    }
                }
                ?: throw NoEligibleUpdateException(channel)
            val (dto, asset) = releaseWithAsset

            val tag = dto.tagName?.takeIf { it.isNotBlank() }
                ?: dto.name?.takeIf { it.isNotBlank() }
                ?: error("Release has no tag/name")

            AppUpdate(
                tag = tag,
                title = dto.name?.takeIf { it.isNotBlank() } ?: tag,
                notes = dto.body.orEmpty(),
                releaseUrl = dto.htmlUrl,
                assetName = asset.name,
                assetUrl = asset.browserDownloadUrl,
                assetSizeBytes = asset.size
            )
        }
    }
}
