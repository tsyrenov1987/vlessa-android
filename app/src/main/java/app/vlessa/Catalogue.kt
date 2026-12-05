package app.vlessa

import android.content.Context
import app.vlessa.core.Core
import app.vlessa.core.Fetched
import java.io.File

/** Turns what the person gave (a code, a link, keys) into a checked catalogue; network, call off the main thread. */
object Catalogue {
    fun import(context: Context, input: String): Fetched {
        // olcrtc paths are offered only when this build carries the helper that hosts them.
        val olc = File(context.applicationInfo.nativeLibraryDir, "libolcrtc.so")
        Core.setHostedKinds(if (olc.canExecute()) "olcrtc" else "")
        val link = AccessCode.link(input) ?: input.trim()
        val fetched = AccessCode.walk(link, { it.ok }, { it.error }, SignedDoors::fetch) { Core.importCatalogue(it) }
        return if (fetched.ok) fetched.copy(source = AccessCode.kept(link, fetched.source)) else fetched
    }
}
