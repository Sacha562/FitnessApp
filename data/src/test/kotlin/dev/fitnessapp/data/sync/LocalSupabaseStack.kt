package dev.fitnessapp.data.sync

import java.util.concurrent.TimeUnit

/**
 * The local Supabase stack `fitnessapp_test` (`supabase/tests/local/config.toml`) as [SyncEndToEndTest] uses it. The
 * address and the container names are fixed here, so the test can reach neither a live project nor another local stack.
 * The server objects it calls come from `supabase/tests/local/sync_e2e_setup.sql`.
 */
internal object LocalSupabaseStack {
    const val URL = "http://127.0.0.1:55321"
    private const val DB_CONTAINER = "supabase_db_fitnessapp_test"
    private const val REST_CONTAINER = "supabase_rest_fitnessapp_test"
    private const val DOCKER_TIMEOUT_S = 60L

    /** The stack's publishable key, passed by `supabase/tests/run_sync_e2e.sh`; empty in every other test run. */
    val publishableKey: String = System.getProperty("fitness.syncE2eKey").orEmpty()

    /** Runs [statement] as the database owner; returns the unaligned rows, one per line. */
    fun sql(statement: String): List<String> =
        docker(listOf("exec", "-i", DB_CONTAINER, "psql", "-U", "postgres", "-d", "postgres", "-qAt", "-v", "ON_ERROR_STOP=1"), statement)
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun createUser(id: String, email: String, password: String) {
        sql("select fitness_private.e2e_create_user('$id', '$email', '$password');")
    }

    fun ids(table: String, userId: String): Set<String> = ids(listOf(table), userId).getValue(table)

    /** The ids of the user's rows per table, read with one statement. */
    fun ids(tables: List<String>, userId: String): Map<String, Set<String>> {
        val rows = sql(tables.joinToString(" union all ") { "select '$it ' || id from fitness.$it where user_id = '$userId'" } + ";")
            .groupBy({ it.substringBefore(' ') }, { it.substringAfter(' ') })
        return tables.associateWith { rows[it].orEmpty().toSortedSet() }
    }

    /** The trigger refuses this `set_logs` row with SQLSTATE P0002 until [accept]. */
    fun refuse(rowId: String) {
        sql("insert into fitness_private.e2e_refused (row_id) values ('$rowId');")
    }

    fun accept(rowId: String) {
        sql("delete from fitness_private.e2e_refused where row_id = '$rowId';")
    }

    /** Freezes PostgREST: requests reach the stack and are never answered, like a phone that loses its connection. */
    fun disconnect() {
        docker(listOf("pause", REST_CONTAINER))
    }

    fun reconnect() {
        if (docker(listOf("inspect", "-f", "{{.State.Paused}}", REST_CONTAINER)).trim() == "true") docker(listOf("unpause", REST_CONTAINER))
    }

    private fun docker(args: List<String>, input: String = ""): String {
        val process = ProcessBuilder(listOf("docker") + args).redirectErrorStream(true).start()
        process.outputStream.use { it.write(input.toByteArray()) }
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(DOCKER_TIMEOUT_S, TimeUnit.SECONDS)) { "docker ${args.first()} did not finish" }
        check(process.exitValue() == 0) { "docker ${args.joinToString(" ")} failed: $output" }
        return output
    }
}
