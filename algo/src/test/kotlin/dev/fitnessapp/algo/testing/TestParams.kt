package dev.fitnessapp.algo.testing

import dev.fitnessapp.algo.core.params.ParamView

/** The bundled defaults (params 1.0.10) as a fresh [ParamView] per call. */
object TestParams {
    val text: String = requireNotNull(TestParams::class.java.getResource("/fitness/params/default-params-1.0.10.json")) {
        "bundled params file missing"
    }.readText(Charsets.UTF_8)

    private val base = ParamView.fromParamsFile(text)

    fun defaults(): ParamView = base.fork()

    private val v109 = ParamView.fromParamsFile(
        requireNotNull(TestParams::class.java.getResource("/fitness/params/default-params-1.0.9.json")).readText(Charsets.UTF_8),
    )

    /** Params 1.0.9, for worked examples and replays written under it (SSE-1's trend before D149). */
    fun v109(): ParamView = v109.fork()
}
