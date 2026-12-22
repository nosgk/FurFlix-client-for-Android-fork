package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRecommendationEngineTest {

    private val nowMs = 1_750_000_000_000L
    private val dayMs = 86_400_000L

    @Test
    fun `cold start stays active below threshold and when all signals are blocked`() {
        val fourSeeds = (1..4).map { i ->
            RecommendationSeed(
                source = RecommendationSignalSource.HISTORY,
                tags = listOf("tag$i"),
                interactedAtMs = nowMs
            )
        }
        val underThreshold = LocalRecommendationEngine.buildProfile(fourSeeds, nowMs = nowMs)
        assertTrue(underThreshold.isColdStart)
        assertEquals(4, underThreshold.signalCount)

        val fiveSeeds = fourSeeds + RecommendationSeed(
            source = RecommendationSignalSource.HISTORY,
            tags = listOf("tag5"),
            interactedAtMs = nowMs
        )
        val ready = LocalRecommendationEngine.buildProfile(fiveSeeds, nowMs = nowMs)
        assertFalse(ready.isColdStart)
        assertEquals(5, ready.signalCount)

        val allBlockedSeeds = (1..6).map {
            RecommendationSeed(
                source = RecommendationSignalSource.FAVORITED,
                tags = listOf("bannedtag"),
                artist = "Blocked_User",
                interactedAtMs = nowMs
            )
        }
        val blockedProfile = LocalRecommendationEngine.buildProfile(
            seeds = allBlockedSeeds,
            mutedWords = listOf("bannedtag"),
            blockedArtists = listOf("blocked_user"),
            nowMs = nowMs
        )
        assertTrue(blockedProfile.isColdStart)
        assertTrue(blockedProfile.tagWeights.isEmpty())
        assertTrue(blockedProfile.artistWeights.isEmpty())
    }

    @Test
    fun `source weights category weights generic penalty and 60-day recency decay apply`() {
        val seeds = listOf(
            RecommendationSeed(RecommendationSignalSource.DOWNLOADED, tags = listOf("dl_tag"), interactedAtMs = nowMs),
            RecommendationSeed(RecommendationSignalSource.FAVORITED, tags = listOf("fav_tag"), interactedAtMs = nowMs),
            RecommendationSeed(RecommendationSignalSource.WATCHED, tags = listOf("watch_tag"), interactedAtMs = nowMs),
            RecommendationSeed(RecommendationSignalSource.SEARCH, tags = listOf("search_tag"), interactedAtMs = nowMs),
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("hist_tag"), interactedAtMs = nowMs),
            RecommendationSeed(
                source = RecommendationSignalSource.HISTORY,
                species = "kitsune",
                theme = "cyberpunk",
                tags = listOf("synthwave", "kitsune", "anthro"),
                category = "landscapes",
                title = "Neon harbor",
                interactedAtMs = nowMs
            ),
            RecommendationSeed(
                source = RecommendationSignalSource.HISTORY,
                tags = listOf("old_tag"),
                interactedAtMs = nowMs - 60L * dayMs
            )
        )
        val profile = LocalRecommendationEngine.buildProfile(seeds, nowMs = nowMs)
        val w = profile.tagWeights

        assertTrue(w.getValue("dl_tag") > w.getValue("fav_tag"))
        assertTrue(w.getValue("fav_tag") > w.getValue("watch_tag"))
        assertTrue(w.getValue("watch_tag") > w.getValue("search_tag"))
        assertTrue(w.getValue("search_tag") > w.getValue("hist_tag"))

        // Duplicate "kitsune" in species (1.3) and tags (1.0) retains only the max weight per seed.
        assertEquals(0.8 * 1.3, w.getValue("kitsune"), 1e-6)
        assertTrue(w.getValue("kitsune") > w.getValue("cyberpunk"))
        assertTrue(w.getValue("cyberpunk") > w.getValue("synthwave"))
        assertTrue(w.getValue("synthwave") > w.getValue("landscapes"))
        assertTrue(w.getValue("landscapes") > w.getValue("harbor"))

        // Generic tag receives 0.25x penalty relative to a specific tag.
        assertEquals(w.getValue("synthwave") * 0.25, w.getValue("anthro"), 1e-6)

        // Dual-horizon half-life: long-term is 0.5 at 60 days; blended decays faster than long-term.
        assertEquals(profile.longTermTagWeights.getValue("hist_tag") * 0.5, profile.longTermTagWeights.getValue("old_tag"), 1e-6)
        assertTrue(w.getValue("old_tag") < profile.longTermTagWeights.getValue("old_tag"))

        val fiveDaySeeds = listOf(
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("now_t"), interactedAtMs = nowMs),
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("d5_t"), interactedAtMs = nowMs - 5L * dayMs)
        )
        val fiveDayProfile = LocalRecommendationEngine.buildProfile(fiveDaySeeds, nowMs = nowMs)
        assertEquals(
            fiveDayProfile.shortTermTagWeights.getValue("now_t") * 0.5,
            fiveDayProfile.shortTermTagWeights.getValue("d5_t"),
            1e-6
        )
    }

    @Test
    fun `ranking combines cooccurrence artist affinity metadata enrichment denylist seen and dedupe`() {
        val seeds = listOf(
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("dragon", "cyberpunk"), submissionId = "seen-1"),
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("otter", "forest")),
            RecommendationSeed(RecommendationSignalSource.WATCHED, artist = "Star_Fox"),
            RecommendationSeed(RecommendationSignalSource.FAVORITED, tags = listOf("synthwave")),
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("meadow"))
        )
        val profile = LocalRecommendationEngine.buildProfile(seeds, nowMs = nowMs)

        // Co-occurrence: dragon+cyberpunk shares a seed, dragon+forest does not (equal tag weights).
        val cooccurMatch = Submission(id = "1", authorUsername = "u1", tags = listOf("dragon", "cyberpunk"))
        val separateMatch = Submission(id = "2", authorUsername = "u2", tags = listOf("dragon", "forest"))
        val cooccurRanked = LocalRecommendationEngine.rankCandidates(listOf(separateMatch, cooccurMatch), profile)
        assertEquals(listOf("1", "2"), cooccurRanked.map { it.id })

        // Artist affinity + canonical slug matching.
        val watchedArtistPost = Submission(id = "3", authorUsername = "starfox", tags = listOf("unrelated"))
        val otherArtistPost = Submission(id = "4", authorUsername = "nobody", tags = listOf("unrelated"))
        val artistRanked = LocalRecommendationEngine.rankCandidates(listOf(otherArtistPost, watchedArtistPost), profile)
        assertEquals(listOf("3", "4"), artistRanked.map { it.id })

        // Metadata provider enrichment + dedupe + seen filtering.
        val plain = Submission(id = "5", authorUsername = "u5")
        val enriched = Submission(id = "6", authorUsername = "u6")
        val duplicateEnriched = Submission(id = "6", authorUsername = "u6")
        val seen = Submission(id = "seen-1", authorUsername = "starfox", tags = listOf("dragon", "cyberpunk"))
        val metaRanked = LocalRecommendationEngine.rankCandidates(
            candidates = listOf(plain, enriched, duplicateEnriched, seen),
            profile = profile,
            excludeSeen = true,
            metadataProvider = { sub ->
                if (sub.id == "6") CandidateMetadata(tags = listOf("synthwave"), favorites = 500) else null
            }
        )
        assertEquals(listOf("6", "5"), metaRanked.map { it.id })

        val withSeen = LocalRecommendationEngine.rankCandidates(
            candidates = listOf(plain, seen),
            profile = profile,
            excludeSeen = false
        )
        assertEquals(listOf("seen-1", "5"), withSeen.map { it.id })

        // Denylist: ignores #comment lines, blocks phrases and sub-tokens, avoids Scunthorpe on tags,
        // and blocks canonical artist names.
        val muted = listOf("# comment_only", "ass", "bad phrase")
        val blockedArtists = listOf("Bad_Artist")
        val candidates = listOf(
            Submission(id = "ok-comment", title = "Quiet", tags = listOf("comment_only")),
            Submission(id = "ok-grass", title = "Field", tags = listOf("grass")),
            Submission(id = "drop-subtoken", title = "Field", tags = listOf("bad_ass")),
            Submission(id = "drop-phrase", title = "Contains a bad phrase here"),
            Submission(id = "drop-artist", title = "Nice art", authorUsername = "badartist"),
            Submission(id = "drop-author-display", title = "Nice art", author = "~Bad_Artist")
        )
        val filtered = LocalRecommendationEngine.rankCandidates(
            candidates = candidates,
            profile = profile,
            mutedWords = muted,
            blockedArtists = blockedArtists
        )
        assertEquals(listOf("ok-comment", "ok-grass"), filtered.map { it.id })
    }

    @Test
    fun `artist diversity penalty prevents one creator from dominating the top`() {
        val profile = LocalRecommendationEngine.buildProfile(
            (1..5).map {
                RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("synthwave"))
            }
        )
        val candidates = listOf(
            Submission(id = "a1", authorUsername = "alpha", tags = listOf("synthwave")),
            Submission(id = "a2", authorUsername = "alpha", tags = listOf("synthwave")),
            Submission(id = "a3", authorUsername = "alpha", tags = listOf("synthwave")),
            Submission(id = "b1", authorUsername = "beta", tags = listOf("synthwave"))
        )
        val ranked = LocalRecommendationEngine.rankCandidates(candidates, profile)
        assertEquals(listOf("a1", "b1", "a2", "a3"), ranked.map { it.id })
    }

    @Test
    fun `buildRecallQuery prefers specific tags quotes hyphens and falls back to artists`() {
        val tagProfile = LocalTagProfile(
            tagWeights = mapOf("anthro" to 99.0, "synthwave" to 10.0, "sci-fi" to 8.0, "blocked" to 50.0),
            artistWeights = mapOf("alpha" to 20.0),
            cooccurrence = emptyMap(),
            signalCount = 10,
            seenSubmissionIds = emptySet(),
            isColdStart = false
        )
        val tagPlan = LocalRecommendationEngine.buildRecallQuery(
            profile = tagProfile,
            mutedWords = listOf("blocked"),
            maxTags = 2
        )
        assertFalse(tagPlan.usesArtists)
        assertEquals("all", tagPlan.range)
        assertEquals("extended", tagPlan.mode)
        assertEquals("@keywords synthwave | \"sci-fi\"", tagPlan.query)

        val artistOnlyProfile = LocalTagProfile(
            tagWeights = emptyMap(),
            artistWeights = mapOf("artistone" to 10.0, "artist-two" to 8.0, "evil" to 50.0),
            cooccurrence = emptyMap(),
            signalCount = 6,
            seenSubmissionIds = emptySet(),
            isColdStart = false
        )
        val artistPlan = LocalRecommendationEngine.buildRecallQuery(
            profile = artistOnlyProfile,
            blockedArtists = listOf("Evil")
        )
        assertTrue(artistPlan.usesArtists)
        assertEquals("all", artistPlan.range)
        assertEquals("@lower artistone | \"artist-two\"", artistPlan.query)

        val allRangeArtistPlan = LocalRecommendationEngine.buildRecallQuery(
            profile = artistOnlyProfile,
            defaultRange = "all"
        )
        assertEquals("all", allRangeArtistPlan.range)

        // Multi-select content type filter maps cleanly to FA SearchFilters
        val baseFilters = SearchFilters()
        val allTypes = RecommendationTypeFilter.applyToSearchFilters(baseFilters, emptySet())
        assertTrue(allTypes.typeArt && allTypes.typeStory && allTypes.typeMusic && allTypes.typeVideo && allTypes.typePhoto && allTypes.typeFlash && allTypes.typePoetry)
        val storyAndMusic = RecommendationTypeFilter.applyToSearchFilters(
            baseFilters,
            setOf(RecommendationTypeFilter.STORY, RecommendationTypeFilter.MUSIC)
        )
        assertFalse(storyAndMusic.typeArt)
        assertTrue(storyAndMusic.typeStory)
        assertTrue(storyAndMusic.typeMusic)
        assertFalse(storyAndMusic.typePhoto)

        val emptyPlan = LocalRecommendationEngine.buildRecallQuery(
            LocalTagProfile(emptyMap(), emptyMap(), emptyMap(), 0, emptySet(), true)
        )
        assertEquals("", emptyPlan.query)
    }

    @Test
    fun `extractSearchTokens strips urls ids directives handles and negations`() {
        assertTrue(LocalRecommendationEngine.extractSearchTokens("https://www.furaffinity.net/view/12345/").isEmpty())
        assertTrue(LocalRecommendationEngine.extractSearchTokens("furaffinity.net/user/foo").isEmpty())
        assertTrue(LocalRecommendationEngine.extractSearchTokens("66212428").isEmpty())
        assertEquals(
            listOf("fox", "red", "panda"),
            LocalRecommendationEngine.extractSearchTokens("@keywords (fox | \"red panda\") -gore !macro @someuser and the")
        )
    }

    @Test
    fun `store helper methods merge without downgrading and handle removals`() {
        val dl = RecommendationSeed(
            source = RecommendationSignalSource.DOWNLOADED,
            tags = listOf("fox"),
            submissionId = "42",
            interactedAtMs = 100L
        )
        val hist = RecommendationSeed(
            source = RecommendationSignalSource.HISTORY,
            tags = listOf("snow", "fox"),
            artist = "artist42",
            submissionId = "42",
            interactedAtMs = 200L
        )
        val other = RecommendationSeed(
            source = RecommendationSignalSource.FAVORITED,
            tags = listOf("wolf"),
            submissionId = "99",
            interactedAtMs = 150L
        )

        val merged = LocalRecommendationEngine.mergeRecord(listOf(other, dl), hist)
        assertEquals(listOf("42", "99"), merged.map { it.submissionId })
        assertEquals(RecommendationSignalSource.DOWNLOADED, merged.first().source)
        assertEquals(listOf("snow", "fox"), merged.first().tags)
        assertEquals("artist42", merged.first().artist)
        assertEquals(200L, merged.first().interactedAtMs)

        // Upgrading lower-priority record succeeds.
        val upgraded = LocalRecommendationEngine.mergeRecord(
            listOf(RecommendationSeed(RecommendationSignalSource.HISTORY, submissionId = "7", interactedAtMs = 10L)),
            RecommendationSeed(RecommendationSignalSource.FAVORITED, submissionId = "7", interactedAtMs = 20L)
        )
        assertEquals(RecommendationSignalSource.FAVORITED, upgraded.first().source)

        // Enforces limit.
        val bounded = LocalRecommendationEngine.mergeRecord(
            merged,
            RecommendationSeed(RecommendationSignalSource.HISTORY, submissionId = "100"),
            limit = 2
        )
        assertEquals(listOf("100", "42"), bounded.map { it.submissionId })

        // applyUnfavorite drops FAVORITED but preserves DOWNLOADED.
        val afterUnfav42 = LocalRecommendationEngine.applyUnfavorite(merged, "42")
        assertEquals(listOf("42", "99"), afterUnfav42.map { it.submissionId })
        val afterUnfav99 = LocalRecommendationEngine.applyUnfavorite(merged, "99")
        assertEquals(listOf("42"), afterUnfav99.map { it.submissionId })

        // removeBySubmissionIds removes requested IDs.
        val afterRemove = LocalRecommendationEngine.removeBySubmissionIds(merged, listOf("42"))
        assertEquals(listOf("99"), afterRemove.map { it.submissionId })

        // updateWatchedArtist adds canonical slug, dedupes, and only removes artist-level WATCHED seeds.
        val withWatch = LocalRecommendationEngine.updateWatchedArtist(merged, "~Cool_Artist", true, nowMs = 300L)
        assertEquals(3, withWatch.size)
        assertEquals("coolartist", withWatch.first().artist)
        assertEquals(RecommendationSignalSource.WATCHED, withWatch.first().source)

        val dedupedWatch = LocalRecommendationEngine.updateWatchedArtist(withWatch, "coolartist", true, nowMs = 400L)
        assertEquals(3, dedupedWatch.size)
        assertEquals(400L, dedupedWatch.first().interactedAtMs)

        val afterUnwatch = LocalRecommendationEngine.updateWatchedArtist(dedupedWatch, "COOL_ARTIST", false)
        assertEquals(listOf("42", "99"), afterUnwatch.map { it.submissionId })
    }

    @Test
    fun `bounce dwell downgrades unengaged history but never downgrades engaged saves`() {
        val sub = Submission(id = "55", authorUsername = "maker", tags = listOf("niche_nope"), title = "Test")
        val initial = listOf(LocalRecommendationEngine.seedFromSubmission(sub, RecommendationSignalSource.HISTORY, nowMs))

        // Sub-400ms swipe glitch is ignored.
        val afterGlitch = LocalRecommendationEngine.mergeDwellRecord(initial, sub, sessionDwellMs = 200L, engaged = false, nowMs = nowMs)
        assertEquals(RecommendationSignalSource.HISTORY, afterGlitch.first().source)

        // 1.5s exit without engagement becomes BOUNCE.
        val afterBounce = LocalRecommendationEngine.mergeDwellRecord(initial, sub, sessionDwellMs = 1_500L, engaged = false, nowMs = nowMs)
        assertEquals(RecommendationSignalSource.BOUNCE, afterBounce.first().source)
        assertEquals(1, afterBounce.first().bounceCount)

        // 1.5s exit WITH engagement (e.g. favorited/zoomed/audio) upgrades instead of bouncing.
        val afterEngaged = LocalRecommendationEngine.mergeDwellRecord(initial, sub, sessionDwellMs = 1_500L, engaged = true, nowMs = nowMs)
        assertEquals(RecommendationSignalSource.DEEP_DWELL, afterEngaged.first().source)
        assertEquals(0, afterEngaged.first().bounceCount)

        // 25s stay upgrades to DEEP_DWELL.
        val afterDeep = LocalRecommendationEngine.mergeDwellRecord(initial, sub, sessionDwellMs = 25_000L, engaged = false, nowMs = nowMs)
        assertEquals(RecommendationSignalSource.DEEP_DWELL, afterDeep.first().source)

        // FAVORITED record is never downgraded by a short revisit.
        val fav = listOf(LocalRecommendationEngine.seedFromSubmission(sub, RecommendationSignalSource.FAVORITED, nowMs))
        val afterFavRevisit = LocalRecommendationEngine.mergeDwellRecord(fav, sub, sessionDwellMs = 1_000L, engaged = false, nowMs = nowMs)
        assertEquals(RecommendationSignalSource.FAVORITED, afterFavRevisit.first().source)
    }

    @Test
    fun `bounce and impression fatigue demote candidates and respect restoration`() {
        val seeds = (1..5).map { i ->
            RecommendationSeed(RecommendationSignalSource.HISTORY, tags = listOf("synthwave"), submissionId = "p$i", interactedAtMs = nowMs)
        } + RecommendationSeed(
            source = RecommendationSignalSource.BOUNCE,
            tags = listOf("disliked_tag"),
            artist = "bounced_artist",
            submissionId = "b1",
            bounceCount = 2,
            interactedAtMs = nowMs
        )
        val impressions = listOf(
            ImpressionRecord(submissionId = "fatigued", tags = listOf("synthwave"), count = 4, lastSeenAtMs = nowMs, clicked = false)
        )
        val profile = LocalRecommendationEngine.buildProfile(seeds, nowMs = nowMs, impressions = impressions)
        assertTrue(profile.negativeTagWeights.containsKey("disliked_tag"))
        assertTrue(profile.negativeArtistWeights.containsKey("bouncedartist"))
        assertTrue("b1" in profile.bouncedSubmissionIds)
        assertEquals(4, profile.impressionFatigueIds["fatigued"])

        val fresh = Submission(id = "fresh", authorUsername = "u1", tags = listOf("synthwave"))
        val fatigued = Submission(id = "fatigued", authorUsername = "u2", tags = listOf("synthwave"))
        val disliked = Submission(id = "bad", authorUsername = "bounced_artist", tags = listOf("disliked_tag"))
        val ranked = LocalRecommendationEngine.rankCandidates(listOf(disliked, fatigued, fresh), profile)
        assertEquals(listOf("fresh", "fatigued", "bad"), ranked.map { it.id })

        // Restoring a bounced tag clears its negative weight.
        val restored = LocalRecommendationEngine.buildProfile(
            seeds,
            nowMs = nowMs,
            ignoredBounceTags = listOf("disliked_tag"),
            ignoredBounceArtists = listOf("bounced_artist")
        )
        assertFalse(restored.negativeTagWeights.containsKey("disliked_tag"))
        assertFalse(restored.negativeArtistWeights.containsKey("bouncedartist"))
    }

    @Test
    fun `recall rotation sessionSalt secondary channel and exploration interleaving work`() {
        val weights = (1..14).associate { i -> "tag_${i.toString().padStart(2, '0')}" to (100.0 - i) }
        val profile = LocalTagProfile(
            tagWeights = weights,
            artistWeights = mapOf("favmaker" to 20.0),
            cooccurrence = emptyMap(),
            signalCount = 20,
            seenSubmissionIds = emptySet(),
            isColdStart = false,
            shortTermTagWeights = mapOf("tag_12" to 50.0, "tag_13" to 45.0)
        )
        val plan0 = LocalRecommendationEngine.buildRecallQuery(profile, maxTags = 8, sessionSalt = 0)
        val plan1 = LocalRecommendationEngine.buildRecallQuery(profile, maxTags = 8, sessionSalt = 1)
        assertTrue(plan0.query.contains("tag_01"))
        assertTrue(plan1.query.contains("tag_01"))
        assertFalse(plan0.query == plan1.query)
        assertEquals(LocalRecommendationEngine.CHANNEL_ARTIST, plan0.secondaryChannel)
        assertEquals(LocalRecommendationEngine.CHANNEL_SHORT_TERM, plan1.secondaryChannel)

        val primary = (1..8).map { Submission(id = "p$it") }
        val explore = listOf(Submission(id = "e1"), Submission(id = "p2"), Submission(id = "e2"))
        val mixed = LocalRecommendationEngine.interleaveExploration(primary, explore, ratio = 0.25)
        assertEquals(listOf("p1", "p2", "p3"), mixed.take(3).map { it.id })
        assertTrue("e1" in mixed.map { it.id })
        assertEquals(mixed.size, mixed.map { it.id }.distinct().size)
    }

    @Test
    fun `insights snapshot computes maturity entropy dwell histogram and suppression state`() {
        val seeds = listOf(
            RecommendationSeed(RecommendationSignalSource.DOWNLOADED, tags = listOf("dragon", "synthwave"), artist = "a1", dwellMs = 45_000L, fileType = "art", species = "Dragon", theme = "Sci-Fi", interactedAtMs = nowMs),
            RecommendationSeed(RecommendationSignalSource.FAVORITED, tags = listOf("kitsune"), artist = "a2", dwellMs = 20_000L, fileType = "music", interactedAtMs = nowMs - dayMs),
            RecommendationSeed(RecommendationSignalSource.BOUNCE, tags = listOf("nope"), artist = "a3", dwellMs = 1_200L, bounceCount = 1, interactedAtMs = nowMs)
        )
        val storeState = RecommendationStoreState(
            seeds = seeds,
            impressions = listOf(ImpressionRecord("imp1", count = 3, lastSeenAtMs = nowMs)),
            suppressedTags = listOf("muted_soft"),
            explorationLevel = ExplorationLevel.EXPLORE.key
        )
        val profile = LocalRecommendationEngine.buildProfile(seeds, nowMs = nowMs, impressions = storeState.impressions, suppressedTags = storeState.suppressedTags)
        val plan = LocalRecommendationEngine.buildRecallQuery(profile, suppressedTags = storeState.suppressedTags, explorationLevel = ExplorationLevel.EXPLORE)
        val insight = RecommendationInsights.build(storeState, seeds, profile, plan, mutedWordCount = 2, blockedArtistCount = 1, nowMs = nowMs)

        assertTrue(insight.isColdStart)
        assertEquals(2, insight.positiveSignalCount)
        assertEquals(1, insight.bounceCount)
        assertTrue(insight.diversityScore > 0.5f)
        assertEquals(ExplorationLevel.EXPLORE, insight.explorationLevel)
        assertEquals(listOf("muted_soft"), insight.suppressedTags)
        assertEquals(2, insight.mutedWordCount)
        assertEquals(1, insight.blockedArtistCount)
        assertEquals(1, insight.dwellHistogram[0])
        assertEquals(1, insight.dwellHistogram[2])
        assertEquals(1, insight.dwellHistogram[3])
        assertTrue(insight.hasAnyStoredData)
    }

    @Test
    fun `favorited submission fast exit is never bounced and later engagement clears bounce count`() {
        val sub = Submission(id = "77", authorUsername = "maker", tags = listOf("kitsune"), title = "Art")
        val initial = listOf(LocalRecommendationEngine.seedFromSubmission(sub, RecommendationSignalSource.HISTORY, nowMs))

        // Submission already/optimistically favorited with engaged=false must still become FAVORITED.
        val afterFavFastExit = LocalRecommendationEngine.mergeDwellRecord(
            existing = initial,
            submission = sub.copy(isFavorited = true),
            sessionDwellMs = 900L,
            engaged = false,
            nowMs = nowMs + 900L
        )
        assertEquals(RecommendationSignalSource.FAVORITED, afterFavFastExit.first().source)
        assertEquals(0, afterFavFastExit.first().bounceCount)
        assertTrue(afterFavFastExit.first().engaged)

        // Previously bounced post cleared once user engages or merges a favorite.
        val bounced = LocalRecommendationEngine.mergeDwellRecord(initial, sub, sessionDwellMs = 1_100L, engaged = false, nowMs = nowMs)
        assertEquals(RecommendationSignalSource.BOUNCE, bounced.first().source)
        val recovered = LocalRecommendationEngine.mergeRecord(
            bounced,
            LocalRecommendationEngine.seedFromSubmission(sub, RecommendationSignalSource.FAVORITED, nowMs + 5_000L)
        )
        assertEquals(RecommendationSignalSource.FAVORITED, recovered.first().source)
        assertEquals(0, recovered.first().bounceCount)
        assertTrue(recovered.first().engaged)
    }

    @Test
    fun `leaderboard tags are shielded from bounce penalties and forgiven by newer saves`() {
        val lovedSeeds = (1..8).map { i ->
            RecommendationSeed(
                source = RecommendationSignalSource.FAVORITED,
                tags = listOf("dragon"),
                artist = "favartist",
                submissionId = "fav-$i",
                interactedAtMs = nowMs - 2L * dayMs
            )
        }
        val mixedBounce = RecommendationSeed(
            source = RecommendationSignalSource.BOUNCE,
            tags = listOf("dragon", "unwanted_outlier"),
            artist = "favartist",
            submissionId = "b-mix",
            interactedAtMs = nowMs - dayMs
        )
        val profile = LocalRecommendationEngine.buildProfile(lovedSeeds + mixedBounce, nowMs = nowMs)
        val dragonNeg = profile.negativeTagWeights["dragon"] ?: 0.0
        val outlierNeg = profile.negativeTagWeights["unwanted_outlier"] ?: 0.0
        assertTrue("Expected outlier ($outlierNeg) >> shielded top tag ($dragonNeg)", outlierNeg > dragonNeg * 5.0)
        assertTrue("dragon" in profile.protectedBounceTags)

        // Two newer favorites containing the outlier completely forgive the older bounce.
        val forgivenSeeds = lovedSeeds + mixedBounce + listOf(
            RecommendationSeed(RecommendationSignalSource.FAVORITED, tags = listOf("unwanted_outlier"), submissionId = "f1", interactedAtMs = nowMs - 1_000L),
            RecommendationSeed(RecommendationSignalSource.FAVORITED, tags = listOf("unwanted_outlier"), submissionId = "f2", interactedAtMs = nowMs)
        )
        val forgivenProfile = LocalRecommendationEngine.buildProfile(forgivenSeeds, nowMs = nowMs)
        assertFalse(forgivenProfile.negativeTagWeights.containsKey("unwanted_outlier"))
    }

    @Test
    fun `focused exploration keeps index 0 and retains tighter recall anchors`() {
        assertEquals(0, ExplorationLevel.entries.indexOf(ExplorationLevel.FOCUSED))
        val weights = (1..14).associate { i -> "tag_${i.toString().padStart(2, '0')}" to (100.0 - i) }
        val profile = LocalTagProfile(
            tagWeights = weights,
            artistWeights = emptyMap(),
            cooccurrence = emptyMap(),
            signalCount = 20,
            seenSubmissionIds = emptySet(),
            isColdStart = false
        )
        val focusedSalt1 = LocalRecommendationEngine.buildRecallQuery(
            profile, maxTags = 8, sessionSalt = 1, explorationLevel = ExplorationLevel.FOCUSED
        )
        val exploreSalt1 = LocalRecommendationEngine.buildRecallQuery(
            profile, maxTags = 8, sessionSalt = 1, explorationLevel = ExplorationLevel.EXPLORE
        )
        // Focused anchors top 6 tags even when rotated; explore only anchors top 2.
        assertTrue(focusedSalt1.query.contains("tag_06"))
        assertFalse(exploreSalt1.query.contains("tag_03"))
    }

    @Test
    fun `custom preference tags boost weights lift cold start shield bounces and obey denylist`() {
        val custom = listOf(
            CustomTagPreference(tag = "Dragon", weight = 4.5f, addedAtMs = nowMs),
            CustomTagPreference(tag = "otter", weight = 0.8f, addedAtMs = nowMs),
            CustomTagPreference(tag = "blocked_custom", weight = 5.0f, addedAtMs = nowMs)
        )
        val bounceOnCustom = listOf(
            RecommendationSeed(
                source = RecommendationSignalSource.BOUNCE,
                tags = listOf("dragon", "bad_side_tag"),
                submissionId = "b-cust",
                interactedAtMs = nowMs
            )
        )
        val profile = LocalRecommendationEngine.buildProfile(
            seeds = bounceOnCustom,
            mutedWords = listOf("blocked_custom"),
            customTags = custom,
            nowMs = nowMs
        )
        // Custom tags lift cold-start even with zero positive browsing seeds.
        assertFalse(profile.isColdStart)
        assertTrue("dragon" in profile.customTagKeys)
        assertTrue("otter" in profile.customTagKeys)
        assertFalse("blocked_custom" in profile.tagWeights)
        assertTrue(profile.tagWeights.getValue("dragon") > profile.tagWeights.getValue("otter") * 4.0)
        // Custom pinned tag is shielded from bounce penalties.
        assertTrue("dragon" in profile.protectedBounceTags)
        assertFalse(profile.negativeTagWeights.containsKey("dragon"))

        val dragonPost = Submission(id = "d1", authorUsername = "u1", tags = listOf("dragon"))
        val otterPost = Submission(id = "o1", authorUsername = "u2", tags = listOf("otter"))
        val ranked = LocalRecommendationEngine.rankCandidates(listOf(otterPost, dragonPost), profile)
        assertEquals(listOf("d1", "o1"), ranked.map { it.id })
    }
}
