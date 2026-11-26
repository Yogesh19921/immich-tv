package app.immichtv.core.api

/** Loads the JSON captured from the public Immich demo server (see fixtures/README.md). */
internal object Fixtures {
    fun text(name: String): String {
        val stream = Fixtures::class.java.classLoader!!.getResourceAsStream("fixtures/$name.json")
            ?: error("fixture fixtures/$name.json not found on the test classpath")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    inline fun <reified T> decode(name: String): T = ImmichJson.decodeFromString<T>(text(name))
}
