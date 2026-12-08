package dev.visualpakku.desktop

import java.io.File
import java.nio.file.Files
import java.util.jar.JarFile

/**
 * Loads the app's UI classes on a low-priority background thread right after start. Otherwise the
 * JVM loads each one the first time a screen needs it, on the UI thread: opening the first pack used
 * to freeze for about half a second while hundreds of classes (screens, rows, their lambdas) loaded.
 * Loading only, no initialising: nothing runs, so this can't change behaviour.
 */
object ClassWarmup {
    private val prefixes = listOf("dev/visualpakku/desktop/ui/", "dev/visualpakku/desktop/state/", "dev/visualpakku/core/")

    fun start() {
        Thread({
            runCatching {
                val loader = ClassWarmup::class.java.classLoader
                val source = ClassWarmup::class.java.protectionDomain?.codeSource?.location?.toURI()?.let { File(it) } ?: return@runCatching
                names(source).forEach { name -> runCatching { Class.forName(name, false, loader) } }
            }
        }, "class-warmup").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** Class names under [prefixes] in a jar or a classes folder (`gradle run`); core may sit in its own jar or folder next to it. */
    private fun names(source: File): Sequence<String> {
        val roots = buildList {
            add(source)
            // the core module: a sibling jar (packaged app) or classes folder (gradle run)
            System.getProperty("java.class.path").split(File.pathSeparator).map(::File)
                .filter { it.path.contains("core") }.forEach { add(it) }
        }.distinct()
        return roots.asSequence().flatMap { root ->
            when {
                root.isFile && root.name.endsWith(".jar") -> JarFile(root).use { jar ->
                    jar.entries().asSequence().map { it.name }.filter { n -> n.endsWith(".class") && prefixes.any { n.startsWith(it) } }.toList()
                }.asSequence()
                root.isDirectory -> Files.walk(root.toPath()).use { s ->
                    s.filter { it.toString().endsWith(".class") }.map { root.toPath().relativize(it).toString().replace(File.separatorChar, '/') }
                        .filter { n -> prefixes.any { n.startsWith(it) } }.toList()
                }.asSequence()
                else -> emptySequence()
            }
        }.map { it.removeSuffix(".class").replace('/', '.') }.filterNot { it.endsWith("module-info") }
    }
}
