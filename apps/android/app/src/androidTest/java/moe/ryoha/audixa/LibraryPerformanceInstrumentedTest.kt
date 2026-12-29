package moe.ryoha.audixa

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.text.Normalizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.ryoha.audixa.data.AudixaDatabase
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt in with -e audixaPerf true on a device with a populated library. No playback or sync. */
@RunWith(AndroidJUnit4::class)
class LibraryPerformanceInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun timeCatalog() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("audixaPerf") == "true")
        val app = instrumentation.targetContext.applicationContext as Application
        val store = ViewModelStore()
        lateinit var model: AudixaViewModel
        try {
            val start = SystemClock.elapsedRealtime()
            instrumentation.runOnMainSync {
                model = AudixaViewModel(app)
                store.put("perf", model)
            }
            logElapsed("createModel", start)
            withTimeout(30_000) { model.uiState.first { it.workRows.isNotEmpty() } }
            logElapsed("modelWorks", start)
            val state = withTimeout(30_000) {
                model.uiState.first { it.trackRows.isNotEmpty() && it.creatorRows.isNotEmpty() && it.creatorLabelsByWorkId.isNotEmpty() }
            }
            logElapsed("modelLoaded", start)
            Log.i(TAG, "works=${state.workRows.size} tracks=${state.trackRows.size} visibleTracks=${state.visibleTrackRows.size}")
            val dao = AudixaDatabase.get(app).catalogDao()
            repeat(3) {
                var read = SystemClock.elapsedRealtime()
                dao.getWorkSearchRows()
                logElapsed("readWorks", read)
                read = SystemClock.elapsedRealtime()
                dao.getTrackLibraryRows()
                logElapsed("readTracks", read)
                read = SystemClock.elapsedRealtime()
                dao.getCreatorLibraryRows()
                logElapsed("readCreators", read)
            }
            val tracks = state.copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks)
            for (query in listOf("", "a", "as", "asmr", "zzzaudixaperfzzz", "ドラマ", "a")) {
                val search = SystemClock.elapsedRealtime()
                val matches = tracks.copy(query = query).filteredLibraryItems
                logElapsed("filterTracks(${matches.size})", search)
            }
        } finally {
            instrumentation.runOnMainSync { store.clear() }
        }
    }

    @Test
    fun rapidKeyEventsKeepTheWholeQueryAndClearReturnsToTheLibrary() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("audixaPerf") == "true")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: AudixaViewModel
            scenario.onActivity { model = ViewModelProvider(it)[AudixaViewModel::class.java] }
            val workCount = countMatcher("ワーク")
            awaitCount(workCount)
            val field = compose.onNode(hasSetTextAction())
            field.performClick()
            // A Japanese hardware IME can convert Latin letters to kana and digits to full width.
            val query = "1234567890123456"
            InstrumentationRegistry.getInstrumentation().sendStringSync(query)
            compose.waitUntil(5_000) {
                Normalizer.normalize(model.uiState.value.query, Normalizer.Form.NFKC) == query
            }
            assertEquals(model.uiState.value.query, field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            compose.onNodeWithContentDescription("検索をクリア").performClick()
            compose.waitUntil(5_000) { model.uiState.value.query.isEmpty() }
            field.performTextInput("朗読ドラマ")
            field.performTextInput(" zzzaudixaperfzzz")
            compose.waitUntil(5_000) { model.uiState.value.query == "朗読ドラマ zzzaudixaperfzzz" }
            awaitText("一致なし")
            compose.onNodeWithContentDescription("検索をクリア").performClick()
            awaitCount(workCount)
            assertEquals("", model.uiState.value.query)
        }
    }

    @Test
    fun timeLibraryInteractions() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("audixaPerf") == "true")
        val start = SystemClock.elapsedRealtime()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: AudixaViewModel
            scenario.onActivity { model = ViewModelProvider(it)[AudixaViewModel::class.java] }
            val workCount = countMatcher("ワーク")
            val trackCount = countMatcher("トラック")
            awaitCount(workCount)
            logElapsed("launchToWorks", start)
            compose.waitUntil(30_000) { model.uiState.value.trackRows.isNotEmpty() }
            val state = model.uiState.value
            Log.i(TAG, "works=${state.workRows.size} tracks=${state.trackRows.size} visibleTracks=${state.visibleTrackRows.size}")
            repeat(3) {
                measure("workSearch") {
                    scenario.onActivity { model.setQuery("zzzaudixaperfzzz") }
                    awaitText("一致なし")
                }
                measure("clearSearch") {
                    scenario.onActivity { model.setQuery("") }
                    awaitCount(workCount)
                }
            }
            measure("tracks") {
                scenario.onActivity { model.setLibraryDisplayUnit(LibraryDisplayUnit.Tracks) }
                awaitCount(trackCount)
            }
            repeat(3) {
                measure("trackSearch") {
                    scenario.onActivity { model.setQuery("zzzaudixaperfzzz") }
                    awaitText("一致なし")
                }
                measure("clearTracks") {
                    scenario.onActivity { model.setQuery("") }
                    awaitCount(trackCount)
                }
            }
            measure("settings") {
                compose.onNodeWithContentDescription("設定").performClick()
                awaitText("ストレージ")
            }
        }
    }

    private fun countMatcher(label: String): SemanticsMatcher {
        val count = Regex("[1-9][0-9]* $label")
        return SemanticsMatcher("positive $label count") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { count.matches(it.text) } == true
        }
    }

    private fun awaitCount(matcher: SemanticsMatcher) {
        compose.waitUntil(30_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun awaitText(value: String) {
        compose.waitUntil(30_000) { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun measure(label: String, block: () -> Unit) {
        val start = SystemClock.elapsedRealtime()
        block()
        logElapsed(label, start)
    }

    private fun logElapsed(label: String, start: Long) {
        Log.i(TAG, "$label=${SystemClock.elapsedRealtime() - start}ms")
    }

    private companion object {
        const val TAG = "AudixaPerf"
    }
}
