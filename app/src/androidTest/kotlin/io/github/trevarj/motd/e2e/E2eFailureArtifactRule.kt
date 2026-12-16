package io.github.trevarj.motd.e2e

import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.io.PlatformTestStorageRegistry
import dagger.hilt.android.EntryPointAccessors
import io.github.trevarj.motd.MainActivity
import io.github.trevarj.motd.MotdApplication
import io.github.trevarj.motd.di.RequiredE2eEntryPoint
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Writes allowlisted structural diagnostics before closing the activity scenario. */
class E2eFailureArtifactRule(
    private val holder: ScenarioHolder,
    private val milestones: E2eMilestoneRecorder,
) : TestWatcher() {
    private val threadSampler = Executors.newSingleThreadScheduledExecutor()
    private var failure: Throwable? = null
    private var description: Description? = null

    override fun starting(description: Description) {
        this.description = description
        // This is the launcher-visible post-start boundary. It contains only the fixed test id;
        // AGP collects it through AndroidX test storage without relying on app data directories.
        writeOutput("required-e2e/started.jsonl", "{\"test\":\"${safeName()}\"}\n", append = true)
        val path = "${artifactPrefix()}/thread-snapshots.jsonl"
        val runner = Thread.currentThread()
        val main = Looper.getMainLooper().thread
        val startedAt = SystemClock.elapsedRealtime()
        threadSampler.scheduleWithFixedDelay(
            {
                val snapshot =
                    JSONObject()
                        .put("elapsedMs", SystemClock.elapsedRealtime() - startedAt)
                        .put("milestone", milestones.latest()?.let(::JSONObject))
                        .put("instrumentation", threadSnapshot(runner))
                        .put("main", threadSnapshot(main))
                writeOutput(path, "$snapshot\n", append = true)
            },
            30,
            60,
            TimeUnit.SECONDS,
        )
        // Arm the app's own decision journal for the whole journey. It is opt-in and off by
        // default, records classification/ids/counts only, and is exported below on failure —
        // control-flow defects like the history-paging demand race are otherwise observable as a row
        // count and nothing else, which is a CI cycle per hypothesis.
        runCatching { diagnostics().setEnabled(true) }
    }

    override fun failed(
        e: Throwable,
        description: Description,
    ) {
        failure = e
        capture()
    }

    override fun succeeded(description: Description) {
        milestones.record("test_body_completed")
    }

    override fun finished(description: Description) {
        try {
            if (failure != null) capture()
        } finally {
            try {
                milestones.record("scenario_closing")
                holder.close()
            } finally {
                threadSampler.shutdown()
            }
        }
    }

    private fun threadSnapshot(thread: Thread): JSONObject =
        JSONObject()
            .put("state", thread.state.name)
            .put("frames", JSONArray(thread.stackTrace.take(32).map { "${it.className}.${it.methodName}:${it.lineNumber}" }))

    /**
     * Directory the running journey's structural artifacts live in, so a journey-owned diagnostic
     * lands beside them under the same collected `required-e2e` tree instead of inventing a path.
     */
    fun artifactPrefix(): String = "required-e2e/${safeName()}"

    private fun capture() {
        val error = failure ?: return
        val prefix = artifactPrefix()
        writeOutput(
            "$prefix/failure.json",
            "{\"test\":\"${safeName()}\",\"throwable\":\"${error::class.java.name}\",\"frames\":[" +
                error.stackTrace.take(20).joinToString(",") { "\"${it.className}.${it.methodName}:${it.lineNumber}\"" } + "]}",
        )
        writeOutput("$prefix/route.json", "{\"screen\":\"unavailable\"}")
        writeOutput("$prefix/semantics.json", "{\"tags\":[],\"bounds\":[]}")
        writeOutput("$prefix/lazy-state.json", "{\"visible\":[]}")
        writeOutput("$prefix/connections.json", "{\"states\":[]}")
        writeOutput("$prefix/milestones.jsonl", milestones.render())
        exportDiagnostics("$prefix/diagnostics.log")
    }

    /** The app journal for this journey, or nothing at all if the app side is unreachable. */
    private fun exportDiagnostics(path: String) {
        runCatching {
            val logger = diagnostics()
            PlatformTestStorageRegistry.getInstance().openOutputFile(path, false).use { output ->
                runBlocking { logger.exportTo(output) }
            }
        }
    }

    private fun diagnostics(): DiagnosticLogger {
        val app =
            InstrumentationRegistry
                .getInstrumentation()
                .targetContext
                .applicationContext as MotdApplication
        return EntryPointAccessors
            .fromApplication(app, RequiredE2eEntryPoint::class.java)
            .diagnostics()
    }

    private fun safeName(): String =
        (description?.className.orEmpty() + "_" + description?.methodName.orEmpty())
            .replace(Regex("[^A-Za-z0-9_.-]"), "_")

    private fun writeOutput(
        path: String,
        content: String,
        append: Boolean = false,
    ) {
        PlatformTestStorageRegistry.getInstance().openOutputFile(path, append).bufferedWriter().use {
            it.write(content)
        }
    }
}

class ScenarioHolder {
    var scenario: ActivityScenario<MainActivity>? = null

    fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    fun close() {
        val owned = scenario ?: return
        scenario = null
        val finishRequested =
            runCatching {
                owned.onActivity { it.finishAndRemoveTask() }
            }.isSuccess
        if (finishRequested) {
            // ActivityScenario's monitor can remain RESUMED after recreate even though the current
            // activity accepted a terminal finish request. Waiting for idle is sufficient cleanup;
            // calling close again would wait on the stale monitor until its hard timeout.
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        } else {
            owned.close()
        }
    }
}
