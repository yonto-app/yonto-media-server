package app.yonto.media

import java.io.IOException
import kotlin.system.exitProcess

fun main() {
    val settings = try {
        Settings.fromEnvironment()
    } catch (refused: BadSettings) {
        System.err.println(refused.message)
        exitProcess(1)
    }
    // The JDK's server goes on without its own threads once one dies of a lack of memory, answering nobody. A request's
    // thread is only that request's.
    Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
        try {
            failure.printStackTrace()
        } finally {
            if (failure is Error && thread.name != MediaServer.REQUEST_THREAD) Runtime.getRuntime().halt(1)
        }
    }
    val server = try {
        MediaServer(settings).start()
    } catch (taken: IOException) {
        System.err.println("Can't listen on ${settings.host ?: "every address"}, port ${settings.port}: ${taken.message}. Set PORT to one that is free, or HOST to an address of this machine.")
        exitProcess(1)
    }
    Runtime.getRuntime().addShutdownHook(Thread(server::close))
    println("Yonto Media Server on port ${server.port}, serving ${settings.folder}")
    if (settings.token == null) println("OPEN is on: anybody who can reach this server can see and play everything in the folder.")
}
