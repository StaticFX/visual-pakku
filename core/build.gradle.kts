import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-library`
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        // build lambdas and string templates as plain classes at compile time; by default the JVM spins
        // them up on first use, on the UI thread, which made opening a pack stall for half a second
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

dependencies {
    // Pakku is an implementation detail of core: the UI must never see its types.
    implementation(libs.pakku.core)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

// The app version, readable at runtime (AppVersion.current).
val generateVersion by tasks.registering {
    val version = project.version.toString()
    val out = layout.buildDirectory.dir("generated/version")
    inputs.property("version", version)
    outputs.dir(out)
    doLast { out.get().file("dev/visualpakku/core/version.properties").asFile.apply { parentFile.mkdirs(); writeText("version=$version\n") } }
}
sourceSets.main { resources.srcDir(generateVersion) }

// The app's texts: src/main/i18n/strings.<lang>.properties become one Kotlin object, S, with a function
// per text (S.cancel, S.modsCount(n)). Compiled in; a missing translation or a placeholder that doesn't
// match between the languages fails the build. English is the source and the doc comment of each.
val generateStrings by tasks.registering {
    val dir = layout.projectDirectory.dir("src/main/i18n")
    val out = layout.buildDirectory.dir("generated/i18n")
    inputs.dir(dir)
    outputs.dir(out)
    doLast {
        fun load(lang: String): LinkedHashMap<String, String> {
            val p = Properties()
            dir.file("strings.$lang.properties").asFile.reader(Charsets.UTF_8).use { p.load(it) }
            return linkedMapOf<String, String>().apply { p.stringPropertyNames().sorted().forEach { put(it, p.getProperty(it)) } }
        }
        val en = load("en"); val de = load("de")
        val problems = mutableListOf<String>()
        (en.keys - de.keys).forEach { problems += "missing in German: $it" }
        (de.keys - en.keys).forEach { problems += "not in English: $it" }
        val ph = Regex("""(?<!\{)\{([A-Za-z][A-Za-z0-9_]*)\}(?!\})""")
        fun params(v: String) = ph.findAll(v).map { it.groupValues[1] }.toList()
        // a placeholder may be in one language only (a value that differs by language, like a fallback word);
        // a plural's number must be in both
        for (k in en.keys.intersect(de.keys)) if (k.endsWith(".many") && ("n" in params(en.getValue(k))) != ("n" in params(de.getValue(k)))) problems += "{n} in one language only: $k"
        // keys and placeholders become Kotlin names: no reserved words
        val reserved = setOf("as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is", "null",
            "object", "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while")
        en.keys.map { it.substringBefore('.') }.distinct().filter { it in reserved }.forEach { problems += "key is a Kotlin keyword: $it" }
        (en.values + de.values).flatMap { params(it) }.distinct().filter { it in reserved }.forEach { problems += "placeholder is a Kotlin keyword: {$it}" }
        if (problems.isNotEmpty()) throw GradleException("strings.*.properties:\n" + problems.joinToString("\n"))
        // a Kotlin string literal for a text: placeholders become ${name}, {{ }} literal braces
        fun lit(v: String): String {
            val sb = StringBuilder("\"")
            var i = 0
            while (i < v.length) {
                val m = ph.matchAt(v, i)
                when {
                    v.startsWith("{{", i) -> { sb.append('{'); i += 2 }
                    v.startsWith("}}", i) -> { sb.append('}'); i += 2 }
                    m != null -> { sb.append("\${").append(m.groupValues[1]).append('}'); i += m.value.length }
                    else -> {
                        when (val c = v[i]) { '\\' -> sb.append("\\\\"); '"' -> sb.append("\\\""); '$' -> sb.append("\\$"); '\n' -> sb.append("\\n"); '\t' -> sb.append("\\t"); else -> sb.append(c) }
                        i++
                    }
                }
            }
            return sb.append('"').toString()
        }
        fun doc(v: String) = "    /** " + v.replace("*/", "*&#47;").replace("\n", " ") + " */\n"
        val names = en.keys.map { it.substringBefore('.') }.distinct()
        val code = StringBuilder()
        code.append("// Generated from src/main/i18n/strings.*.properties by :core:generateStrings. Don't edit.\n")
        code.append("package dev.visualpakku.core.i18n\n\n")
        code.append("@Suppress(\"unused\", \"RemoveRedundantQualifierName\", \"FunctionName\")\n")
        code.append("object S {\n")
        for (name in names) {
            val plural = en.containsKey("$name.one")
            if (plural) {
                val keys = listOf("$name.one", "$name.many")
                val ps = keys.flatMap { params(en.getValue(it)) + params(de.getValue(it)) }.distinct().filter { it != "n" }
                val sig = (listOf("n: Int") + ps.map { "$it: Any?" }).joinToString(", ")
                code.append(doc(en.getValue("$name.many")))
                code.append("    fun $name($sig): String = if (CoreLanguage.de())\n")
                code.append("        (if (n == 1) ${lit(de.getValue("$name.one"))} else ${lit(de.getValue("$name.many"))})\n")
                code.append("        else (if (n == 1) ${lit(en.getValue("$name.one"))} else ${lit(en.getValue("$name.many"))})\n")
            } else {
                val ps = (params(en.getValue(name)) + params(de.getValue(name))).distinct()
                code.append(doc(en.getValue(name)))
                if (ps.isEmpty()) code.append("    val $name: String get() = if (CoreLanguage.de()) ${lit(de.getValue(name))} else ${lit(en.getValue(name))}\n")
                else code.append("    fun $name(${ps.joinToString(", ") { "$it: Any?" }}): String = if (CoreLanguage.de()) ${lit(de.getValue(name))} else ${lit(en.getValue(name))}\n")
            }
        }
        code.append("}\n")
        out.get().file("dev/visualpakku/core/i18n/S.kt").asFile.apply { parentFile.mkdirs(); writeText(code.toString()) }
    }
}
kotlin.sourceSets.main { kotlin.srcDir(generateStrings) }

tasks.test {
    useJUnitPlatform()
}
